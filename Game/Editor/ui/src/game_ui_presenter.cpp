#ifndef NOMINMAX
#define NOMINMAX
#endif
#include "Epidemic/Game/Editor/game_ui_presenter.h"
#include "Epidemic/Game/Editor/image_resource.h"
#include "Epidemic/Game/Editor/project_path.h"
#include "renderer.h"
#include <algorithm>
#include <cmath>
#include <future>
#include <set>
#include <stdexcept>

namespace epidemic::game::editor {
namespace {
namespace u = composition::ui;
namespace p = runtime::presentation;

std::wstring Wide(std::string_view text) {
    const int length = MultiByteToWideChar(CP_UTF8, MB_ERR_INVALID_CHARS, text.data(),
                                           static_cast<int>(text.size()), nullptr, 0);
    if (!length && !text.empty())
        throw std::runtime_error("ui.text_encoding");
    std::wstring out(static_cast<std::size_t>(length), L'\0');
    if (length)
        MultiByteToWideChar(CP_UTF8, MB_ERR_INVALID_CHARS, text.data(),
                            static_cast<int>(text.size()), out.data(), length);
    return out;
}

template <class T> T Take(foundation::Result<T> value) {
    if (!value)
        throw std::runtime_error(value.GetError().code);
    return std::move(value).Value();
}

float F(double n) {
    return static_cast<float>(n);
}

float Alpha(std::uint64_t color, double opacity) {
    return static_cast<float>((color >> 24u) & 255u) / 255 * F(opacity);
}

struct Loaded {
    std::string key, error;
    bool font = false;
    std::vector<std::byte> bytes;
    std::shared_ptr<const ImagePayload> image;
};
} // namespace

struct GameUiPresenter::Impl {
    std::filesystem::path root;
    u::Frame frame;
    std::vector<std::uint64_t> selected;
    std::array<double, 5> draft{};
    double zoom = 1, pan_x = 0, pan_y = 0;

    struct Entry {
        bool font = false;
        std::string error;
        p::RendererTexturePtr texture;
        unsigned width = 0, height = 0;
        std::size_t bytes = 0;
    };

    std::map<std::string, Entry> cache;
    std::future<Loaded> pending;
    std::string loading;
    std::uint64_t epoch = 0, loading_epoch = 0;
    std::size_t resident = 0;

    void Pump(p::Renderer &renderer) {
        if (pending.valid() &&
            pending.wait_for(std::chrono::seconds(0)) == std::future_status::ready) {
            auto ready = pending.get();
            if (loading_epoch == epoch) {
                Entry entry;
                entry.font = ready.font;
                entry.error = ready.error;
                if (entry.error.empty())
                    try {
                        if (ready.font) {
                            renderer.RegisterUiFont(ready.key, ready.bytes);
                            entry.bytes = ready.bytes.size();
                        } else if (ready.image) {
                            entry.texture = renderer.CreateTexture(ready.image->image.width,
                                                                   ready.image->image.height,
                                                                   ready.image->image.pixels);
                            entry.width = ready.image->image.width;
                            entry.height = ready.image->image.height;
                            entry.bytes = ready.image->image.pixels.size();
                        }
                    } catch (const std::exception &e) {
                        entry.error = e.what();
                    }
                if (resident + entry.bytes > 134'217'728) {
                    entry.texture.reset();
                    entry.bytes = 0;
                    entry.error = "ui.resource_budget";
                }
                resident += entry.bytes;
                cache.insert_or_assign(ready.key, std::move(entry));
            }
        }
        std::set<std::string> wanted;
        for (const auto &resource : frame.resources)
            wanted.insert(resource.key);
        for (auto it = cache.begin(); it != cache.end();)
            if (!wanted.contains(it->first)) {
                resident -= it->second.bytes;
                it = cache.erase(it);
            } else
                ++it;
        if (pending.valid() || root.empty())
            return;
        for (const auto &resource : frame.resources)
            if (!cache.contains(resource.key)) {
                auto base = root;
                auto item = resource;
                loading = resource.key;
                loading_epoch = epoch;
                pending = std::async(std::launch::async, [base = std::move(base),
                                                          resource = std::move(item)] {
                    Loaded loaded;
                    loaded.key = resource.key;
                    loaded.font = resource.font;
                    try {
                        if (resource.font)
                            loaded.bytes = Take(ReadCookedFont(base, resource.key));
                        else {
                            ImageResourceLoader reader(base);
                            const auto id = Take(reader.Register(resource.key));
                            const auto artifact = Take(reader.Load({id, reader.GetResourceType()}));
                            loaded.image =
                                std::dynamic_pointer_cast<const ImagePayload>(artifact.payload);
                            if (!loaded.image)
                                throw std::runtime_error("ui.image_payload");
                        }
                    } catch (const std::exception &e) {
                        loaded.error = e.what();
                    }
                    return loaded;
                });
                break;
            }
    }
};

GameUiPresenter::GameUiPresenter() : impl_(std::make_unique<Impl>()) {
}

GameUiPresenter::~GameUiPresenter() = default;

void GameUiPresenter::Set(std::filesystem::path root, u::Frame frame) {
    if (!root.empty()) {
        root = std::filesystem::absolute(root).lexically_normal();
        auto check = ResolveProjectPath(root, "Project.epidemicproj");
        if (!check)
            throw std::runtime_error(check.GetError().code);
    }
    if (impl_->root != root) {
        impl_->root = std::move(root);
        ++impl_->epoch;
        impl_->cache.clear();
        impl_->resident = 0;
    }
    impl_->frame = std::move(frame);
}

std::array<double, 2> GameUiPresenter::Point(double x, double y, double width,
                                             double height) const {
    const auto &f = impl_->frame;
    const double scale = std::min(width / f.width, height / f.height) * impl_->zoom;
    if (scale <= 0)
        return {-1, -1};
    return {(x - (width - f.width * scale) / 2 - impl_->pan_x * width) / scale,
            (y - (height - f.height * scale) / 2 - impl_->pan_y * height) / scale};
}

std::uint64_t GameUiPresenter::Pick(double x, double y, double width, double height,
                                    bool decorative) const {
    const auto point = Point(x, y, width, height);
    const auto hit = u::HitTest(impl_->frame, point[0], point[1], decorative);
    if (decorative) {
        const auto at = std::find_if(impl_->frame.nodes.begin(), impl_->frame.nodes.end(),
                                     [&](const auto &n) { return n.widget == hit; });
        if (at != impl_->frame.nodes.end() && at->instance)
            return at->instance;
    }
    return hit;
}

void GameUiPresenter::Selection(std::vector<std::uint64_t> ids, std::array<double, 5> draft) {
    impl_->selected = std::move(ids);
    impl_->draft = draft;
}

void GameUiPresenter::View(double zoom, double x, double y) {
    if (!std::isfinite(zoom) || !std::isfinite(x) || !std::isfinite(y) || zoom < .1 || zoom > 8 ||
        std::abs(x) > 10 || std::abs(y) > 10)
        throw std::runtime_error("ui.view_bounds");
    impl_->zoom = zoom;
    impl_->pan_x = x;
    impl_->pan_y = y;
}

std::size_t GameUiPresenter::ResourceCount() const {
    return impl_->cache.size();
}

std::array<std::size_t, 2> GameUiPresenter::FontStatus() const {
    std::array<std::size_t, 2> result{};
    for (const auto &[key, entry] : impl_->cache) {
        (void)key;
        if (entry.font) {
            ++result[entry.error.empty() ? 0 : 1];
        }
    }
    return result;
}

void GameUiPresenter::Pump(p::Renderer &renderer) {
    impl_->Pump(renderer);
}

void GameUiPresenter::Draw(p::Renderer &renderer, float width, float height) {
    const auto &frame = impl_->frame;
    if (frame.nodes.empty())
        return;
    const float scale = std::min(width / F(frame.width), height / F(frame.height)) * F(impl_->zoom),
                offset_x = (width - F(frame.width) * scale) / 2 + F(impl_->pan_x) * width,
                offset_y = (height - F(frame.height) * scale) / 2 + F(impl_->pan_y) * height;
    renderer.PushTransform(D2D1::Matrix3x2F::Scale(scale, scale) *
                               D2D1::Matrix3x2F::Translation(offset_x, offset_y),
                           1);
    for (auto node : frame.nodes) {
        const bool selected = std::find(impl_->selected.begin(), impl_->selected.end(),
                                        node.widget) != impl_->selected.end();
        if (selected) {
            node.bounds.x += impl_->draft[0];
            node.bounds.y += impl_->draft[1];
            node.bounds.w = std::max(0., node.bounds.w + impl_->draft[2]);
            node.bounds.h = std::max(0., node.bounds.h + impl_->draft[3]);
            node.rotation += impl_->draft[4];
        }
        const float x = F(node.bounds.x), y = F(node.bounds.y), w = F(node.bounds.w),
                    h = F(node.bounds.h);
        if (w <= 0 || h <= 0)
            continue;
        renderer.Clip(F(node.clip.x), F(node.clip.y), F(node.clip.w), F(node.clip.h));
        renderer.PushTransform(D2D1::Matrix3x2F::Rotation(F(node.rotation), {x + w / 2, y + h / 2}),
                               F(node.opacity));
        auto background = node.enabled ? (node.pressed   ? node.style.pressed
                                          : node.hovered ? node.style.hover
                                                         : node.style.background)
                                       : node.style.disabled;
        const auto foreground = static_cast<unsigned>(node.style.foreground & 0xffffffu);
        if (node.kind != u::Kind::Canvas && node.kind != u::Kind::Text &&
            node.kind != u::Kind::Image && node.kind != u::Kind::Reusable)
            renderer.RoundRect(x, y, w, h, F(node.style.radius),
                               static_cast<unsigned>(background & 0xffffffu), Alpha(background, 1));
        if (node.image && node.kind != u::Kind::Canvas && node.kind != u::Kind::Text) {
            const auto resource =
                std::find_if(frame.resources.begin(), frame.resources.end(), [&](const auto &r) {
                    return !r.font && r.id == node.image && r.region == node.region;
                });
            if (resource != frame.resources.end()) {
                const auto entry = impl_->cache.find(resource->key);
                if (entry != impl_->cache.end() && entry->second.texture) {
                    const auto &r = resource->crop;
                    float sx = F(r.x), sy = F(r.y),
                          sw = r.w > 0 ? F(r.w) : static_cast<float>(entry->second.width),
                          sh = r.h > 0 ? F(r.h) : static_cast<float>(entry->second.height), dx = x,
                          dy = y, dw = w, dh = h;
                    if (node.image_mode == 0 && sw > 0 && sh > 0) {
                        const float s = std::min(w / sw, h / sh);
                        dw = sw * s;
                        dh = sh * s;
                        dx += (w - dw) / 2;
                        dy += (h - dh) / 2;
                    }
                    if (node.image_mode == 1 && sw > 0 && sh > 0 && w > 0 && h > 0) {
                        const float ratio = w / h;
                        if (sw / sh > ratio) {
                            const float cropped = sh * ratio;
                            sx += (sw - cropped) / 2;
                            sw = cropped;
                        } else {
                            const float cropped = sw / ratio;
                            sy += (sh - cropped) / 2;
                            sh = cropped;
                        }
                    }
                    if (node.image_mode == 3) {
                        const float border = std::min({8.f, sw / 3, sh / 3, w / 3, h / 3});
                        const std::array<float, 4> xs{sx, sx + border, sx + sw - border, sx + sw},
                            ys{sy, sy + border, sy + sh - border, sy + sh},
                            xd{x, x + border, x + w - border, x + w},
                            yd{y, y + border, y + h - border, y + h};
                        for (std::size_t row = 0; row < 3; ++row)
                            for (std::size_t col = 0; col < 3; ++col)
                                renderer.TextureRegion(entry->second.texture, xd[col], yd[row],
                                                       xd[col + 1] - xd[col], yd[row + 1] - yd[row],
                                                       xs[col], ys[row], xs[col + 1] - xs[col],
                                                       ys[row + 1] - ys[row], 1, false, foreground);
                    } else
                        renderer.TextureRegion(entry->second.texture, dx, dy, dw, dh, sx, sy, sw,
                                               sh, 1, false, foreground);
                } else {
                    const auto message = entry != impl_->cache.end() && !entry->second.error.empty()
                                             ? Wide(entry->second.error)
                                             : L"Image loading";
                    renderer.Text(message, x, y, 14, 0xffaa77, w);
                }
            }
        }
        if (node.kind != u::Kind::Canvas && node.kind != u::Kind::Text &&
            node.kind != u::Kind::Image && Alpha(node.style.border, 1) > 0) {
            const auto color = static_cast<unsigned>(node.style.border & 0xffffffu);
            renderer.Line(x, y, x + w, y, color, 1, Alpha(node.style.border, 1));
            renderer.Line(x + w, y, x + w, y + h, color, 1, Alpha(node.style.border, 1));
            renderer.Line(x + w, y + h, x, y + h, color, 1, Alpha(node.style.border, 1));
            renderer.Line(x, y + h, x, y, color, 1, Alpha(node.style.border, 1));
        }
        const double fraction =
            node.maximum > node.minimum
                ? std::clamp((node.value - node.minimum) / (node.maximum - node.minimum), 0., 1.)
                : 0;
        if (node.kind == u::Kind::Progress || node.kind == u::Kind::Slider) {
            if (node.kind == u::Kind::Progress && node.image_mode == 1)
                renderer.Rect(x + w * .35f, y + h * (1 - F(fraction)), w * .3f, h * F(fraction),
                              foreground, Alpha(node.style.foreground, 1));
            else
                renderer.Rect(x, y + h * .35f, w * F(fraction), h * .3f, foreground,
                              Alpha(node.style.foreground, 1));
            if (node.kind == u::Kind::Slider)
                renderer.Circle(x + w * F(fraction), y + h / 2, std::min(8.f, h / 3), foreground);
        }
        if (node.kind == u::Kind::Checkbox) {
            renderer.Rect(x + 4, y + 4, std::max(0.f, std::min(24.f, h - 8)),
                          std::max(0.f, std::min(24.f, h - 8)),
                          static_cast<unsigned>(node.style.border & 0xffffffu));
            if (node.value != 0)
                renderer.Rect(x + 8, y + 8, std::max(0.f, std::min(16.f, h - 16)),
                              std::max(0.f, std::min(16.f, h - 16)), foreground);
        }
        std::string font;
        if (node.font) {
            const auto r = std::find_if(frame.resources.begin(), frame.resources.end(),
                                        [&](const auto &entry) {
                                            return entry.font && entry.id == node.font;
                                        });
            if (r != frame.resources.end())
                font = r->key;
        }
        if (!node.text.empty() && node.kind != u::Kind::Image && node.kind != u::Kind::Canvas) {
            const float inset = node.kind == u::Kind::Checkbox ? 34.f : 4.f;
            renderer.UiText(font, Wide(node.text), x + inset, y + 2, std::max(0.f, w - inset - 4),
                            std::max(0.f, h - 4), F(node.style.font_size), foreground,
                            Alpha(node.style.foreground, 1), node.text_overflow == 0,
                            static_cast<unsigned>(node.text_align), node.text_overflow == 2);
        }
        if (!node.problem.empty())
            renderer.Text(Wide(node.problem), x, y, 12, 0xff7777, w);
        if (node.focused || selected) {
            const unsigned color =
                selected ? 0xaacbff : static_cast<unsigned>(node.style.focus & 0xffffffu);
            renderer.Line(x, y, x + w, y, color, 2);
            renderer.Line(x + w, y, x + w, y + h, color, 2);
            renderer.Line(x + w, y + h, x, y + h, color, 2);
            renderer.Line(x, y + h, x, y, color, 2);
            if (selected) {
                renderer.Rect(x + w - 5, y + h - 5, 10, 10, color);
                const float cx = x + w / 2, cy = y + h / 2;
                if (std::abs(cx - F(frame.width) / 2) < 8)
                    renderer.Line(F(frame.width) / 2, 0, F(frame.width) / 2, F(frame.height),
                                  0x786884, 1, .6f);
                if (std::abs(cy - F(frame.height) / 2) < 8)
                    renderer.Line(0, F(frame.height) / 2, F(frame.width), F(frame.height) / 2,
                                  0x786884, 1, .6f);
            }
        }
        renderer.PopTransform();
        renderer.Unclip();
    }
    if (frame.partial)
        renderer.Text(L"Debug partial tick — last committed UI values", 8, 8, 16, 0xffd479, 900);
    if (frame.mock)
        renderer.Text(L"MOCK PREVIEW — not gameplay values", 8, F(frame.height) - 26, 16, 0xffd479,
                      900);
    renderer.PopTransform();
}
} // namespace epidemic::game::editor
