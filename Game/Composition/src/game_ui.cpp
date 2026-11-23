#include "Epidemic/Game/Composition/game_ui.h"
#include <algorithm>
#include <charconv>
#include "Epidemic/Foundation/string_id.h"
#include <optional>
#include <cmath>
#include <iomanip>
#include <limits>
#include <locale>
#include <set>
#include <sstream>
#include <type_traits>

namespace epidemic::game::composition::ui {
namespace {
foundation::Error Error(std::string_view code) {
    return foundation::Error::Create(code, "native game UI rejected");
}

template <class T> foundation::Result<T> Fail(std::string_view code) {
    return foundation::Result<T>::Failure(Error(code));
}

bool Finite(double v) {
    return std::isfinite(v) && std::abs(v) <= 1000000;
}

bool Text(std::string_view s, std::size_t max = 4096) {
    if (s.size() > max)
        return false;
    for (std::size_t i = 0; i < s.size();) {
        const auto c = static_cast<unsigned char>(s[i++]);
        if (!c)
            return false;
        if (c < 128)
            continue;
        unsigned n = 0;
        std::uint32_t v = 0, min = 0;
        if (c >= 0xc2 && c <= 0xdf) {
            n = 1;
            v = c & 31u;
            min = 128;
        } else if (c >= 0xe0 && c <= 0xef) {
            n = 2;
            v = c & 15u;
            min = 2048;
        } else if (c >= 0xf0 && c <= 0xf4) {
            n = 3;
            v = c & 7u;
            min = 65536;
        } else
            return false;
        if (n > s.size() - i)
            return false;
        while (n--) {
            const auto d = static_cast<unsigned char>(s[i++]);
            if ((d & 0xc0u) != 0x80)
                return false;
            v = (v << 6u) | (d & 63u);
        }
        if (v < min || v > 0x10ffff || (v >= 0xd800 && v <= 0xdfff))
            return false;
    }
    return true;
}

template <class T> const T *Find(const std::vector<T> &items, Id id) {
    const auto it =
        std::find_if(items.begin(), items.end(), [&](const auto &v) { return v.id == id; });
    return it == items.end() ? nullptr : &*it;
}

template <class IO> void Fields(IO &io, Layout &v) {
    io(v.x, v.y, v.w, v.h, v.ax, v.ay, v.bx, v.by, v.px, v.py, v.min_w, v.min_h, v.max_w, v.max_h,
       v.rotation, v.padding, v.spacing, v.columns, v.mode);
}

template <class IO> void Fields(IO &io, Binding &v) {
    io(v.placement, v.component, v.part, v.field, v.two_way, v.node);
}

template <class IO> void Fields(IO &io, Target &v) {
    io(v.action, v.screen, v.placement, v.asset, v.event, v.argument);
}

template <class IO> void Fields(IO &io, Style &v) {
    io(v.id, v.parent, v.font, v.image, v.name, v.background, v.foreground, v.border, v.hover,
       v.pressed, v.disabled, v.focus, v.font_size, v.radius, v.padding, v.spacing);
}

template <class IO> void Fields(IO &io, Widget &v) {
    io(v.id, v.parent, v.style, v.image, v.region, v.font, v.template_document, v.template_widget,
       v.kind, v.name, v.text, v.options, v.accessibility, v.localization, v.order, v.visible,
       v.enabled, v.clip, v.blocks_input, v.style_override);
    Fields(io, v.layout);
    Fields(io, v.appearance);
    Fields(io, v.binding);
    Fields(io, v.target);
    io(v.minimum, v.maximum, v.value, v.step, v.opacity, v.image_mode, v.text_align,
       v.text_overflow, v.max_length);
    Fields(io, v.maximum_binding);
    io(v.binding_target, v.overrides);
}

template <class IO> void Fields(IO &io, Screen &v) {
    io(v.id, v.document, v.name, v.x, v.y, v.modal);
}

template <class IO> void Fields(IO &io, Transition &v) {
    io(v.id, v.source, v.target, v.widget, v.event, v.predicate, v.action, v.placement);
}

template <class IO> void Fields(IO &io, Rect &v) {
    io(v.x, v.y, v.w, v.h);
}

template <class IO> void Fields(IO &io, Node &v) {
    io(v.document, v.widget, v.kind);
    Fields(io, v.bounds);
    Fields(io, v.clip);
    Fields(io, v.style);
    io(v.text, v.problem, v.image, v.region, v.font, v.value, v.minimum, v.maximum, v.opacity,
       v.rotation, v.enabled, v.focused, v.hovered, v.pressed, v.image_mode, v.text_align,
       v.text_overflow, v.blocks_input, v.source_document, v.source_widget, v.instance, v.parent);
}

template <class IO> void Fields(IO &io, Resource &v) {
    io(v.id, v.region, v.key, v.font);
    Fields(io, v.crop);
}

struct Write {
    std::ostream &stream;

    template <class T> void One(T &v) {
        if constexpr (std::is_same_v<T, std::string>)
            stream << std::quoted(v) << ' ';
        else if constexpr (std::is_enum_v<T>)
            stream << static_cast<unsigned>(v) << ' ';
        else
            stream << v << ' ';
    }

    template <class... T> void operator()(T &...v) {
        (One(v), ...);
    }

    template <class T> bool Vector(std::vector<T> &v, std::size_t limit) {
        if (v.size() > limit)
            return false;
        stream << v.size() << ' ';
        for (auto &item : v)
            Fields(*this, item);
        return bool(stream);
    }
};

struct Read {
    std::istream &stream;

    template <class T> void One(T &v) {
        if constexpr (std::is_same_v<T, std::string>)
            stream >> std::quoted(v);
        else if constexpr (std::is_enum_v<T>) {
            unsigned value = 0;
            stream >> value;
            if (value > 255)
                stream.setstate(std::ios::failbit);
            else
                v = static_cast<T>(value);
        } else
            stream >> v;
    }

    template <class... T> void operator()(T &...v) {
        (One(v), ...);
    }

    template <class T> bool Vector(std::vector<T> &v, std::size_t limit) {
        std::size_t count = 0;
        stream >> count;
        if (!stream || count > limit)
            return false;
        v.resize(count);
        for (auto &item : v)
            Fields(*this, item);
        return bool(stream);
    }
};

template <class IO> bool Fields(IO &io, Document &v) {
    io(v.version, v.id, v.root, v.width, v.height, v.safe_area);
    return io.Vector(v.widgets, 512) && io.Vector(v.styles, 128);
}

template <class IO> bool Fields(IO &io, Flow &v) {
    io(v.version, v.id, v.entry);
    return io.Vector(v.screens, 64) && io.Vector(v.transitions, 256);
}

template <class T> foundation::Result<std::string> EncodeValue(const T &v, std::string_view tag) {
    const auto valid = Validate(v);
    if (!valid)
        return Fail<std::string>(valid.GetError().code);
    std::ostringstream stream;
    stream.imbue(std::locale::classic());
    stream << tag << ' ' << std::setprecision(17);
    Write io{stream};
    auto copy = v;
    if (!Fields(io, copy) || stream.tellp() > 1'048'576)
        return Fail<std::string>("ui.document_budget");
    return foundation::Result<std::string>::Success(stream.str());
}

enum class CodecTag { Document, Flow };

template <class T> foundation::Result<T> DecodeValue(std::string_view bytes, CodecTag kind) {
    const std::string_view tag = kind == CodecTag::Document ? "EPUI-DOCUMENT" : "EPUI-FLOW";
    if (bytes.size() > 1'048'576 || !Text(bytes, 1'048'576))
        return Fail<T>("ui.document_encoding");
    std::istringstream stream{std::string(bytes)};
    stream.imbue(std::locale::classic());
    std::string magic;
    stream >> magic;
    Read io{stream};
    T value;
    if (magic != tag || !Fields(io, value))
        return Fail<T>("ui.document_schema");
    stream >> std::ws;
    if (!stream.eof())
        return Fail<T>("ui.document_unknown_fields");
    auto valid = Validate(value);
    if (!valid)
        return Fail<T>(valid.GetError().code);
    return foundation::Result<T>::Success(std::move(value));
}

Rect Intersect(Rect a, Rect b) {
    double x = std::max(a.x, b.x), y = std::max(a.y, b.y);
    return {x, y, std::max(0., std::min(a.x + a.w, b.x + b.w) - x),
            std::max(0., std::min(a.y + a.h, b.y + b.h) - y)};
}

bool Inside(Rect r, double x, double y) {
    return x >= r.x && y >= r.y && x < r.x + r.w && y < r.y + r.h;
}

bool Interactive(Kind k) {
    return k == Kind::Button || k == Kind::Slider || k == Kind::Checkbox || k == Kind::Dropdown ||
           k == Kind::Input;
}

std::size_t Characters(std::string_view text) {
    return static_cast<std::size_t>(std::count_if(text.begin(), text.end(), [](unsigned char c) {
        return (c & 0xc0u) != 0x80;
    }));
}

bool ValidStyle(const Style &s) {
    const std::array<double, 4> sizes{s.font_size, s.radius, s.padding, s.spacing};
    return std::all_of(sizes.begin(), sizes.end(), Finite) && s.font_size >= 6 &&
           s.font_size <= 256 && s.radius >= 0 && s.radius <= 512 && s.padding >= 0 &&
           s.padding <= 4096 && s.spacing >= 0 && s.spacing <= 4096 &&
           s.background <= 0xffffffffu && s.foreground <= 0xffffffffu && s.border <= 0xffffffffu &&
           s.hover <= 0xffffffffu && s.pressed <= 0xffffffffu && s.disabled <= 0xffffffffu &&
           s.focus <= 0xffffffffu && Text(s.name, 256);
}

std::vector<std::string> Options(std::string_view text) {
    std::vector<std::string> out;
    std::istringstream in{std::string(text)};
    for (std::string s; std::getline(in, s);)
        out.push_back(s);
    return out;
}

Id InstanceId(Id document, Id root, Id widget) {
    return foundation::StringId::FromString("ui.instance." + std::to_string(document) + "." +
                                            std::to_string(root) + "." + std::to_string(widget))
        .Raw();
}

void InstanceParameters(Widget &widget, const Widget &instance) {
    if (!instance.binding.field.empty() && !widget.binding.field.empty()) {
        widget.binding = instance.binding;
    }
    if (!instance.maximum_binding.field.empty())
        widget.maximum_binding = instance.maximum_binding;
    else if (!instance.binding.field.empty() && !widget.maximum_binding.field.empty()) {
        widget.maximum_binding.placement = instance.binding.placement;
        widget.maximum_binding.node = instance.binding.node;
        widget.maximum_binding.component = instance.binding.component;
        widget.maximum_binding.part = instance.binding.part;
    }
    if (instance.target.action != Action::None || (instance.overrides & 32u))
        widget.target = instance.target;
}

Style ResolveStyle(const Document &d, const Widget &w, Style inherited) {
    if (w.style) {
        std::vector<const Style *> chain;
        for (const auto *s = Find(d.styles, w.style); s; s = Find(d.styles, s->parent)) {
            chain.push_back(s);
            if (chain.size() > 128)
                break;
        }
        for (auto it = chain.rbegin(); it != chain.rend(); ++it) {
            const auto font = inherited.font, image = inherited.image;
            inherited = **it;
            if (!inherited.font)
                inherited.font = font;
            if (!inherited.image)
                inherited.image = image;
        }
    }
    if (w.style_override)
        inherited = w.appearance;
    return inherited;
}

struct CompiledWidget {
    Widget value;
    Id children_document = 0, children_root = 0;
};

std::optional<CompiledWidget> CompileWidget(const Documents &docs, const Widget &original,
                                            std::size_t depth = 0) {
    if (depth >= 64)
        return {};
    CompiledWidget result{original, 0, 0};
    if (!original.template_document)
        return result;
    const auto target = docs.find(original.template_document);
    const Widget *source =
        target == docs.end() ? nullptr : Find(target->second.widgets, original.template_widget);
    if (!source)
        return {};
    auto compiled = CompileWidget(docs, *source, depth + 1);
    if (!compiled)
        return {};
    auto &w = result.value;
    const auto &base = compiled->value;
    if (w.kind == Kind::Reusable)
        w.kind = base.kind;
    if (!(w.overrides & 1u))
        w.text = base.text;
    if (!(w.overrides & 2u)) {
        w.image = base.image;
        w.region = base.region;
    }
    if (!(w.overrides & 256u))
        w.options = base.options;
    if (!(w.overrides & 512u))
        w.max_length = base.max_length;
    if (!(w.overrides & 1024u))
        w.text_align = base.text_align;
    if (!(w.overrides & 2048u))
        w.text_overflow = base.text_overflow;
    if (!(w.overrides & 4096u))
        w.image_mode = base.image_mode;
    if (!(w.overrides & 4u))
        w.font = base.font;
    if (!(w.overrides & 8u)) {
        w.minimum = base.minimum;
        w.maximum = base.maximum;
        w.value = base.value;
        w.step = base.step;
    }
    if ((w.kind == Kind::Panel || w.kind == Kind::Horizontal || w.kind == Kind::Vertical ||
         w.kind == Kind::Grid || w.kind == Kind::Scroll) &&
        base.binding.field.empty())
        w.binding = {};
    if (!(w.overrides & 16u)) {
        w.binding_target = base.binding_target;
        if (w.binding.field.empty())
            w.binding = base.binding;
        if (w.maximum_binding.field.empty())
            w.maximum_binding = base.maximum_binding;
    }
    if (w.target.action == Action::None && !(w.overrides & 32u))
        w.target = base.target;
    if (!(w.overrides & 64u)) {
        w.visible = w.visible && base.visible;
        w.enabled = w.enabled && base.enabled;
        w.opacity *= base.opacity;
    }
    if (!w.style_override && !w.style) {
        w.appearance = ResolveStyle(target->second, base, {});
        w.style_override = true;
    }
    result.children_document =
        compiled->children_document ? compiled->children_document : target->first;
    result.children_root = compiled->children_root ? compiled->children_root : source->id;
    return result;
}
} // namespace

foundation::Result<void> Validate(const Document &d) {
    if (d.version != 1)
        return Fail<void>("ui.document_version");
    if (!d.id || !d.root || d.widgets.empty() || d.widgets.size() > 512 || d.styles.size() > 128 ||
        !Finite(d.width) || !Finite(d.height) || d.width < 64 || d.height < 64 || d.width > 8192 ||
        d.height > 8192 || !Finite(d.safe_area) || d.safe_area < 0 ||
        d.safe_area * 2 >= std::min(d.width, d.height))
        return Fail<void>("ui.document_bounds");
    std::set<Id> ids, styles;
    for (const auto &s : d.styles) {
        if (!ValidStyle(s) || !s.id || !styles.insert(s.id).second || !Text(s.name, 256) ||
            !Finite(s.font_size) || s.font_size < 6 || s.font_size > 256 || !Finite(s.radius) ||
            s.radius < 0 || s.radius > 512 || s.background > 0xffffffffu ||
            s.foreground > 0xffffffffu || s.border > 0xffffffffu || s.hover > 0xffffffffu ||
            s.pressed > 0xffffffffu || s.disabled > 0xffffffffu || s.focus > 0xffffffffu)
            return Fail<void>("ui.style_invalid");
    }
    for (const auto &s : d.styles) {
        std::set<Id> visited;
        for (const Style *p = &s; p; p = Find(d.styles, p->parent)) {
            if (!visited.insert(p->id).second)
                return Fail<void>("ui.style_cycle");
            if (p->parent && !Find(d.styles, p->parent))
                return Fail<void>("ui.style_missing");
        }
    }
    for (const auto &w : d.widgets) {
        const auto &l = w.layout;
        const std::array<double, 23> numbers{l.x,
                                             l.y,
                                             l.w,
                                             l.h,
                                             l.ax,
                                             l.ay,
                                             l.bx,
                                             l.by,
                                             l.px,
                                             l.py,
                                             l.min_w,
                                             l.min_h,
                                             l.max_w,
                                             l.max_h,
                                             l.rotation,
                                             l.padding,
                                             l.spacing,
                                             w.minimum,
                                             w.maximum,
                                             w.value,
                                             w.step,
                                             w.opacity,
                                             w.appearance.font_size};
        if (!ValidStyle(w.appearance) || (w.overrides & ~std::uint64_t{8191}) || !w.id ||
            !ids.insert(w.id).second || static_cast<unsigned>(w.kind) > 14 ||
            static_cast<unsigned>(w.target.action) > 11 || w.order < 0 || w.order > 1000000 ||
            !Text(w.name, 256) || w.name.empty() || !Text(w.text) || !Text(w.options) ||
            !Text(w.accessibility, 512) || !Text(w.localization, 256) ||
            !Text(w.binding.field, 256) || !Text(w.target.event, 256) || w.image_mode > 3 ||
            w.text_align > 2 || w.text_overflow > 2 || w.max_length > 4096 || w.max_length == 0 ||
            !std::all_of(numbers.begin(), numbers.end(), Finite))
            return Fail<void>("ui.widget_invalid");
        if ((l.mode != 1 && (l.w < 0 || l.h < 0)) || l.ax < 0 || l.ay < 0 || l.bx > 1 || l.by > 1 ||
            l.bx < l.ax || l.by < l.ay || l.px < 0 || l.px > 1 || l.py < 0 || l.py > 1 ||
            l.min_w < 0 || l.min_h < 0 || l.max_w < l.min_w || l.max_h < l.min_h || l.padding < 0 ||
            l.spacing < 0 || l.mode > 2 || l.columns < 1 || l.columns > 64 ||
            w.minimum > w.maximum || w.step <= 0 || w.opacity < 0 || w.opacity > 1 ||
            w.appearance.font_size < 6 || w.appearance.font_size > 256)
            return Fail<void>("ui.layout_range");
        if ((w.binding.two_way && w.target.action != Action::None) || w.binding_target > 4 ||
            w.maximum_binding.two_way || !Text(w.maximum_binding.field, 256) ||
            (w.binding.two_way && (w.kind != Kind::Slider && w.kind != Kind::Checkbox &&
                                   w.kind != Kind::Input && w.kind != Kind::Reusable)))
            return Fail<void>("ui.binding_type");
        if (w.id == d.root) {
            if (w.parent || w.kind != Kind::Canvas)
                return Fail<void>("ui.root_invalid");
        } else if (!w.parent)
            return Fail<void>("ui.parent_missing");
    }
    for (const auto id : styles)
        if (ids.contains(id))
            return Fail<void>("ui.style_identity_collision");
    if (!ids.contains(d.root))
        return Fail<void>("ui.root_missing");
    for (const auto &w : d.widgets) {
        std::set<Id> visited;
        auto *p = &w;
        while (p) {
            if (visited.size() >= 64 || !visited.insert(p->id).second)
                return Fail<void>("ui.parent_cycle");
            if (p->parent && !ids.contains(p->parent))
                return Fail<void>("ui.parent_missing");
            p = Find(d.widgets, p->parent);
        }
    }
    for (const auto &parent : d.widgets)
        if (parent.layout.mode == 2 && parent.kind != Kind::Text)
            for (const auto &child : d.widgets)
                if (child.parent == parent.id &&
                    (child.layout.mode == 1 || child.layout.ax != 0 || child.layout.ay != 0 ||
                     child.layout.bx != 0 || child.layout.by != 0))
                    return Fail<void>("ui.layout_dependency_cycle");
    return foundation::Result<void>::Success();
}

foundation::Result<void> Validate(const Flow &f) {
    if (f.version != 1)
        return Fail<void>("ui.flow_version");
    if (!f.id || f.screens.size() > 64 || f.transitions.size() > 256)
        return Fail<void>("ui.flow_budget");
    std::set<Id> ids;
    for (const auto &s : f.screens)
        if (!s.id || !s.document || !ids.insert(s.id).second || !Text(s.name, 256) ||
            !Finite(s.x) || !Finite(s.y))
            return Fail<void>("ui.screen_invalid");
    if (!f.screens.empty() && !ids.contains(f.entry))
        return Fail<void>("ui.flow_entry");
    for (const auto &t : f.transitions)
        if (!t.id || !ids.insert(t.id).second || !Find(f.screens, t.source) ||
            !Text(t.event, 256) || !Text(t.predicate, 256) ||
            (t.action != Action::Screen && t.action != Action::Overlay &&
             t.action != Action::Back) ||
            ((t.action == Action::Screen || t.action == Action::Overlay) &&
             !Find(f.screens, t.target)))
            return Fail<void>("ui.transition_invalid");
    return foundation::Result<void>::Success();
}

foundation::Result<std::string> Encode(const Document &v) {
    return EncodeValue(v, "EPUI-DOCUMENT");
}

foundation::Result<std::string> Encode(const Flow &v) {
    return EncodeValue(v, "EPUI-FLOW");
}

foundation::Result<Document> DecodeDocument(std::string_view v) {
    return DecodeValue<Document>(v, CodecTag::Document);
}

foundation::Result<Flow> DecodeFlow(std::string_view v) {
    return DecodeValue<Flow>(v, CodecTag::Flow);
}

foundation::Result<std::string> EncodeFrame(const Frame &frame) {
    std::ostringstream out;
    out.imbue(std::locale::classic());
    out << "EPUI-DRAW " << std::setprecision(17);
    Write io{out};
    auto copy = frame;
    io(copy.version, copy.session, copy.tick, copy.revision, copy.width, copy.height, copy.mock,
       copy.partial);
    if (!io.Vector(copy.nodes, 4096) || !io.Vector(copy.resources, 1024) || out.tellp() > 1'048'576)
        return Fail<std::string>("ui.frame_budget");
    return foundation::Result<std::string>::Success(out.str());
}

foundation::Result<Frame> DecodeFrame(std::string_view bytes) {
    if (bytes.size() > 1'048'576 || !Text(bytes, 1'048'576))
        return Fail<Frame>("ui.frame_encoding");
    std::istringstream in{std::string(bytes)};
    in.imbue(std::locale::classic());
    std::string magic;
    in >> magic;
    Read io{in};
    Frame frame;
    io(frame.version, frame.session, frame.tick, frame.revision, frame.width, frame.height,
       frame.mock, frame.partial);
    if (magic != "EPUI-DRAW" || frame.version != 1 || !Finite(frame.width) ||
        !Finite(frame.height) || frame.width < 1 || frame.height < 1 || frame.width > 8192 ||
        frame.height > 8192 || !io.Vector(frame.nodes, 4096) || !io.Vector(frame.resources, 1024))
        return Fail<Frame>("ui.frame_schema");
    in >> std::ws;
    if (!in.eof())
        return Fail<Frame>("ui.frame_unknown_fields");
    for (const auto &n : frame.nodes) {
        const std::array<double, 15> values{n.bounds.x, n.bounds.y, n.bounds.w,
                                            n.bounds.h, n.clip.x,   n.clip.y,
                                            n.clip.w,   n.clip.h,   n.style.font_size,
                                            n.value,    n.minimum,  n.maximum,
                                            n.opacity,  n.rotation, n.style.radius};
        if (!ValidStyle(n.style) || !n.widget || static_cast<unsigned>(n.kind) > 14 ||
            !std::all_of(values.begin(), values.end(), Finite) || n.bounds.w < 0 ||
            n.bounds.h < 0 || n.clip.w < 0 || n.clip.h < 0 || n.style.font_size < 6 ||
            n.style.font_size > 256 || n.minimum > n.maximum || n.opacity < 0 || n.opacity > 1 ||
            !Text(n.text) || !Text(n.problem, 256) || n.image_mode > 3 || n.text_align > 2 ||
            n.text_overflow > 2)
            return Fail<Frame>("ui.frame_node");
    }
    for (const auto &r : frame.resources)
        if (!r.id || r.key.size() != 64 ||
            r.key.find_first_not_of("0123456789abcdef") != std::string::npos || !Finite(r.crop.x) ||
            !Finite(r.crop.y) || !Finite(r.crop.w) || !Finite(r.crop.h) || r.crop.x < 0 ||
            r.crop.y < 0 || r.crop.w < 0 || r.crop.h < 0)
            return Fail<Frame>("ui.frame_resource");
    return foundation::Result<Frame>::Success(std::move(frame));
}

std::vector<Diagnostic> References(const Documents &docs, const Flows &flows) {
    std::vector<Diagnostic> out;
    for (const auto &[id, d] : docs)
        for (const auto &w : d.widgets) {
            if (w.style && !Find(d.styles, w.style))
                out.push_back({id, w.id, "ui.style_missing", true});
            if (w.target.action == Action::Screen || w.target.action == Action::Overlay) {
                bool found = false;
                for (const auto &[flow_id, flow] : flows) {
                    (void)flow_id;
                    if (Find(flow.screens, w.target.screen))
                        found = true;
                }
                if (!found)
                    out.push_back({id, w.id, "ui.action_screen_missing", false});
            }

            if (w.template_document) {
                auto found = docs.find(w.template_document);
                if (found == docs.end() || !Find(found->second.widgets, w.template_widget))
                    out.push_back({id, w.id, "ui.template_missing", false});
            }
        }
    for (const auto &[start, document] : docs) {
        (void)document;
        std::set<Id> path, finished;
        std::function<bool(Id)> cycle = [&](Id current) {
            if (path.contains(current))
                return true;
            if (finished.contains(current))
                return false;
            const auto at = docs.find(current);
            if (at == docs.end())
                return false;
            path.insert(current);
            for (const auto &w : at->second.widgets)
                if (w.template_document && cycle(w.template_document))
                    return true;
            path.erase(current);
            finished.insert(current);
            return false;
        };
        if (cycle(start))
            out.push_back({start, 0, "ui.template_cycle", false});
    }
    for (const auto &[id, f] : flows) {
        for (const auto &transition : f.transitions)
            if (transition.event.starts_with("ButtonClick:")) {
                const auto source = Find(f.screens, transition.source);
                const auto document = source ? docs.find(source->document) : docs.end();
                Id widget = 0;
                const auto text = std::string_view(transition.event).substr(12);
                const auto parsed = std::from_chars(text.data(), text.data() + text.size(), widget);
                if (parsed.ec != std::errc{} || parsed.ptr != text.data() + text.size() ||
                    !widget || document == docs.end() || !Find(document->second.widgets, widget) ||
                    (transition.widget && transition.widget != widget))
                    out.push_back(
                        {id, transition.id, "ui.transition_widget_missing_or_scope", false});
            }
        std::set<Id> reached{f.entry};
        for (std::size_t i = 0; i < f.screens.size(); ++i)
            for (const auto &t : f.transitions)
                if (reached.contains(t.source) && t.target)
                    reached.insert(t.target);
        for (const auto &s : f.screens) {
            if (!docs.contains(s.document))
                out.push_back({id, s.id, "ui.screen_document_missing", false});
            if (!reached.contains(s.id))
                out.push_back({id, s.id, "ui.screen_unreachable", true});
            if (std::none_of(f.transitions.begin(), f.transitions.end(),
                             [&](const auto &t) { return t.source == s.id; }))
                out.push_back({id, s.id, "ui.flow_dead_end", true});
        }
    }
    for (const auto &[id, flow] : flows) {
        std::set<Id> active, done;
        std::function<bool(Id)> cycle = [&](Id screen) {
            if (active.contains(screen))
                return true;
            if (done.contains(screen))
                return false;
            active.insert(screen);
            for (const auto &t : flow.transitions)
                if (t.source == screen && (t.event == "OnEnter" || t.event == "OnExit") &&
                    t.target && cycle(t.target))
                    return true;
            active.erase(screen);
            done.insert(screen);
            return false;
        };
        for (const auto &screen : flow.screens)
            if (cycle(screen.id)) {
                out.push_back({id, screen.id, "ui.flow_automatic_cycle", true});
                break;
            }
    }
    return out;
}

foundation::Result<Frame> LayoutDocument(const Documents &docs, Id id, const Reader &reader,
                                         const ViewState &state, bool mock) {
    const auto found = docs.find(id);
    if (found == docs.end())
        return Fail<Frame>("ui.document_missing");
    const auto valid = Validate(found->second);
    if (!valid)
        return Fail<Frame>(valid.GetError().code);
    Frame frame;
    frame.width = found->second.width;
    frame.height = found->second.height;
    frame.mock = mock;
    std::set<std::pair<Id, Id>> active;

    struct Context {
        Rect parent, clip;
        Style inherited;
        std::size_t depth;
        bool enabled;
        double opacity, rotation;
        const Widget *instance;
        Id display_parent;
    };

    std::function<bool(const Document &, const Widget &, Context)> visit;
    visit = [&](const Document &d, const Widget &original, Context layout) -> bool {
        auto &[parent, clip, inherited, depth, parent_enabled, parent_opacity, parent_rotation,
               instance, display_parent] = layout;
        if (!original.visible)
            return true;
        if (depth >= 64 || frame.nodes.size() >= 2048 || !active.insert({d.id, original.id}).second)
            return false;
        const auto compiled = CompileWidget(docs, original);
        Widget w = compiled ? compiled->value : original;
        const bool template_missing = !compiled;
        if (template_missing && w.kind == Kind::Reusable)
            w.kind = Kind::Panel;
        if (instance) {
            w.id = InstanceId(d.id, display_parent, original.id);
            InstanceParameters(w, *instance);
        }
        Style style = ResolveStyle(d, w, inherited);
        if (w.kind != Kind::Canvas && !(w.overrides & 128u)) {
            w.layout.padding = style.padding;
            w.layout.spacing = style.spacing;
        }
        auto anchors = w.layout;
        if (anchors.mode == 1) {
            if (anchors.ax == anchors.bx) {
                anchors.ax = 0;
                anchors.bx = 1;
            }
            if (anchors.ay == anchors.by) {
                anchors.ay = 0;
                anchors.by = 1;
            }
        }
        Rect bounds{parent.x + anchors.ax * parent.w + w.layout.x,
                    parent.y + anchors.ay * parent.h + w.layout.y,
                    std::clamp((anchors.bx - anchors.ax) * parent.w + w.layout.w, w.layout.min_w,
                               w.layout.max_w),
                    std::clamp((anchors.by - anchors.ay) * parent.h + w.layout.h, w.layout.min_h,
                               w.layout.max_h)};
        bounds.x -= bounds.w * w.layout.px;
        bounds.y -= bounds.h * w.layout.py;
        if (parent_rotation != 0) {
            const double a = parent_rotation * 3.14159265358979323846 / 180.,
                         cx = parent.x + parent.w / 2, cy = parent.y + parent.h / 2,
                         dx = bounds.x + bounds.w / 2 - cx, dy = bounds.y + bounds.h / 2 - cy;
            bounds.x = cx + dx * std::cos(a) - dy * std::sin(a) - bounds.w / 2;
            bounds.y = cy + dx * std::sin(a) + dy * std::cos(a) - bounds.h / 2;
        }
        w.enabled = w.enabled && parent_enabled;
        w.opacity *= parent_opacity;

        if (original.id == d.root)
            bounds = parent;
        std::string text = w.text,
                    problem = template_missing ? "ui.template_missing" : std::string{};
        double value = w.value, maximum = w.maximum;
        if (!w.binding.field.empty()) {
            auto v = reader ? reader(w.binding) : Value{};
            if (v.available) {
                if (w.binding_target == 3 && !v.boolean && (!v.numeric || v.number == 0)) {
                    active.erase({d.id, original.id});
                    return true;
                }
                if (w.binding_target == 4)
                    w.enabled = w.enabled && (v.boolean || (v.numeric && v.number != 0));
                if (w.binding_target < 3) {
                    if (w.binding_target != 2) {
                        const auto at = text.find("{value}");
                        if (at == std::string::npos)
                            text = v.text;
                        else
                            text.replace(at, 7, v.text);
                    }
                    if (w.binding_target != 1)
                        value = v.numeric ? v.number : v.boolean ? 1 : 0;
                }
            } else if (mock) {
                if (w.binding_target < 3)
                    text = "Mock: " + w.binding.field;
                value = (w.minimum + w.maximum) / 2;
            } else
                problem = "ui.binding_unavailable";
        }
        if (!w.maximum_binding.field.empty()) {
            auto v = reader ? reader(w.maximum_binding) : Value{};
            if (v.available && v.numeric && v.number >= w.minimum)
                maximum = v.number;
            else if (!mock)
                problem = "ui.maximum_binding_unavailable";
        }
        if (auto v = state.values.find(w.id);
            v != state.values.end() && (w.binding.field.empty() || w.binding.two_way))
            value = v->second;
        if (auto v = state.text.find(w.id);
            v != state.text.end() && (w.binding.field.empty() || w.binding.two_way))
            text = v->second;
        if (auto v = state.problems.find(w.id); v != state.problems.end() && !v->second.empty())
            problem = v->second;
        // v1 control options: Dropdown choices; Input placeholder (display only).
        if (w.kind == Kind::Input && text.empty() && state.focus != w.id)
            text = w.options;
        if (w.kind == Kind::Dropdown) {
            const auto options = Options(w.options);
            const auto index = value >= 0 && value < static_cast<double>(options.size())
                                   ? static_cast<std::size_t>(value)
                                   : options.size();
            text = index < options.size() ? options[index] : "Select…";
        }
        if (w.layout.mode == 2 && w.kind == Kind::Text) {
            bounds.w = std::clamp(style.font_size * static_cast<double>(Characters(text)),
                                  w.layout.min_w, w.layout.max_w);
            bounds.h = std::clamp(style.font_size * 1.5, w.layout.min_h, w.layout.max_h);
        }
        if (w.layout.mode == 2 && w.kind != Kind::Text) {
            double width = 0, height = 0, sum_width = 0, sum_height = 0;
            std::size_t count = 0;
            for (const auto &child : d.widgets)
                if (child.parent == w.id && child.visible) {
                    width = std::max(width, child.layout.x + child.layout.w);
                    height = std::max(height, child.layout.y + child.layout.h);
                    sum_width += child.layout.w;
                    sum_height += child.layout.h;
                    ++count;
                }
            if (w.kind == Kind::Horizontal)
                width = sum_width + (count ? static_cast<double>(count - 1) * w.layout.spacing : 0);
            if (w.kind == Kind::Vertical)
                height =
                    sum_height + (count ? static_cast<double>(count - 1) * w.layout.spacing : 0);
            bounds.w = std::clamp(width + 2 * w.layout.padding, w.layout.min_w, w.layout.max_w);
            bounds.h = std::clamp(height + 2 * w.layout.padding, w.layout.min_h, w.layout.max_h);
        }
        frame.nodes.push_back({d.id,
                               w.id,
                               w.kind,
                               bounds,
                               clip,
                               style,
                               text,
                               problem,
                               w.image ? w.image : style.image,
                               w.region,
                               w.font ? w.font : style.font,
                               value,
                               w.minimum,
                               maximum,
                               w.opacity,
                               w.layout.rotation + parent_rotation,
                               w.enabled,
                               state.focus == w.id,
                               state.hover == w.id,
                               state.capture == w.id});
        frame.nodes.back().image_mode = w.image_mode;
        frame.nodes.back().text_align = w.text_align;
        frame.nodes.back().text_overflow = w.text_overflow;
        frame.nodes.back().blocks_input = w.blocks_input;
        frame.nodes.back().source_document = d.id;
        frame.nodes.back().source_widget = original.id;
        frame.nodes.back().parent = instance ? display_parent : original.parent;
        frame.nodes.back().instance = instance ? instance->id : 0;
        if (instance)
            frame.nodes.back().document = id;
        Rect inner{bounds.x + w.layout.padding, bounds.y + w.layout.padding,
                   std::max(0., bounds.w - 2 * w.layout.padding),
                   std::max(0., bounds.h - 2 * w.layout.padding)};
        if (w.clip || w.kind == Kind::Scroll || w.kind == Kind::Canvas)
            clip = Intersect(clip, bounds);
        double scroll_offset = 0;
        if (w.kind == Kind::Scroll)
            if (auto at = state.scroll.find(w.id); at != state.scroll.end())
                scroll_offset = at->second;
        std::vector<const Widget *> children;
        for (const auto &child : d.widgets)
            if (child.parent == original.id)
                children.push_back(&child);
        std::stable_sort(children.begin(), children.end(), [](auto a, auto b) {
            return a->order < b->order || (a->order == b->order && a->id < b->id);
        });
        double cursor = 0;
        std::size_t index = 0;
        for (const auto *child : children) {
            Rect placement = inner;
            Widget adjusted = *child;
            if (w.kind == Kind::Horizontal || w.kind == Kind::Vertical || w.kind == Kind::Grid) {
                adjusted.layout.ax = adjusted.layout.ay = adjusted.layout.bx = adjusted.layout.by =
                    adjusted.layout.px = adjusted.layout.py = 0;
                if (w.kind == Kind::Horizontal) {
                    adjusted.layout.x = cursor;
                    adjusted.layout.y = 0;
                    cursor += adjusted.layout.w + w.layout.spacing;
                } else if (w.kind == Kind::Vertical) {
                    adjusted.layout.x = 0;
                    adjusted.layout.y = cursor;
                    cursor += adjusted.layout.h + w.layout.spacing;
                } else {
                    const double columns = static_cast<double>(w.layout.columns);
                    adjusted.layout.w =
                        std::max(0., (inner.w - (columns - 1) * w.layout.spacing) / columns);
                    adjusted.layout.x = static_cast<double>(index % w.layout.columns) *
                                        (adjusted.layout.w + w.layout.spacing);
                    adjusted.layout.y = std::floor(static_cast<double>(index) /
                                                   static_cast<double>(w.layout.columns)) *
                                        (adjusted.layout.h + w.layout.spacing);
                }
                ++index;
            }
            if (w.kind == Kind::Scroll && w.image_mode == 1)
                adjusted.layout.x -= scroll_offset;
            else
                adjusted.layout.y -= scroll_offset;
            if (!visit(d, adjusted,
                       {placement, clip, style, depth + 1, w.enabled, w.opacity,
                        parent_rotation + w.layout.rotation, instance, w.id}))
                return false;
        }
        if (compiled && compiled->children_document) {
            const auto target = docs.find(compiled->children_document);
            if (target != docs.end())
                for (const auto &child : target->second.widgets)
                    if (child.parent == compiled->children_root) {
                        const Widget *context = instance ? instance : &original;
                        if (!visit(target->second, child,
                                   {inner, clip, style, depth + 1, w.enabled, w.opacity,
                                    parent_rotation + w.layout.rotation, context, w.id}))
                            return false;
                    }
        }

        active.erase({d.id, original.id});
        return true;
    };
    const auto &d = found->second;
    const double safe = d.safe_area;
    Rect canvas{safe, safe, d.width - 2 * safe, d.height - 2 * safe};
    if (!visit(d, *Find(d.widgets, d.root),
               {canvas, {0, 0, d.width, d.height}, {}, 0, true, 1, 0, nullptr, 0}))
        return Fail<Frame>("ui.layout_cycle_or_budget");
    if (state.expanded) {
        const auto dropdown =
            std::find_if(frame.nodes.begin(), frame.nodes.end(), [&](const auto &n) {
                return n.widget == state.expanded && n.kind == Kind::Dropdown;
            });
        std::optional<CompiledWidget> popup;
        if (dropdown != frame.nodes.end()) {
            const auto source = docs.find(dropdown->source_document);
            if (source != docs.end())
                if (const auto *widget = Find(source->second.widgets, dropdown->source_widget))
                    popup = CompileWidget(docs, *widget);
        }
        const auto *widget = popup ? &popup->value : nullptr;
        if (dropdown != frame.nodes.end() && widget) {
            const Node base = *dropdown;
            const auto choices = Options(widget->options);
            const std::size_t start = static_cast<std::size_t>(
                                          std::clamp(std::floor(base.value), 0.,
                                                     static_cast<double>(choices.size()))) /
                                      8 * 8,
                              count = std::min<std::size_t>(8, choices.size() > start
                                                                   ? choices.size() - start
                                                                   : 0);
            const double row = std::max(24., base.style.font_size * 1.6),
                         height = row * static_cast<double>(count),
                         top = base.bounds.y + base.bounds.h + height <= frame.height
                                   ? base.bounds.y + base.bounds.h
                                   : std::max(0., base.bounds.y - height);
            for (std::size_t i = 0; i < count; ++i) {
                auto option = base;
                option.kind = Kind::Button;
                option.text = choices[start + i];
                option.bounds = {base.bounds.x, top + static_cast<double>(i) * row, base.bounds.w,
                                 row};
                option.clip = {0, 0, frame.width, frame.height};
                option.value = static_cast<double>(start + i);
                option.blocks_input = true;
                option.pressed = option.value == base.value;
                frame.nodes.push_back(std::move(option));
            }
        }
    }
    return foundation::Result<Frame>::Success(std::move(frame));
}

Id HitTest(const Frame &frame, double x, double y, bool decorative) {
    if (!Finite(x) || !Finite(y))
        return 0;
    for (auto it = frame.nodes.rbegin(); it != frame.nodes.rend(); ++it) {
        if ((!it->enabled && !it->blocks_input) || (it->opacity <= 0 && !it->blocks_input) ||
            (!decorative && !Interactive(it->kind) && !it->blocks_input) || !Inside(it->clip, x, y))
            continue;
        double px = x, py = y;
        if (it->rotation != 0) {
            const double radians = -it->rotation * 3.14159265358979323846 / 180.,
                         cx = it->bounds.x + it->bounds.w / 2, cy = it->bounds.y + it->bounds.h / 2;
            px = cx + (x - cx) * std::cos(radians) - (y - cy) * std::sin(radians);
            py = cy + (x - cx) * std::sin(radians) + (y - cy) * std::cos(radians);
        }
        if (Inside(it->bounds, px, py))
            return it->widget;
    }
    return 0;
}

Document Empty(Id id) {
    Document d;
    d.id = id;
    d.root = 1;
    Widget root;
    root.id = 1;
    root.kind = Kind::Canvas;
    root.name = "Canvas";
    root.layout.w = d.width;
    root.layout.h = d.height;
    root.layout.padding = 0;
    d.widgets.push_back(root);
    return d;
}

Flow EmptyFlow(Id id) {
    Flow f;
    f.id = id;
    return f;
}

void Session::Reset() {
    flow_ = 0;
    stack_.clear();
    views_.clear();
    last_sequence_ = 0;
    pending_signals_.clear();
}

foundation::Result<void> Session::Start(Id flow, const Flows &flows) {
    Reset();
    auto it = flows.find(flow);
    if (it == flows.end() || !Find(it->second.screens, it->second.entry))
        return Fail<void>("ui.flow_entry");
    flow_ = flow;
    stack_.push_back(it->second.entry);
    pending_signals_.emplace_back(it->second.entry, "OnEnter");
    return foundation::Result<void>::Success();
}

foundation::Result<void> Session::Navigate(Action action, Id screen, const Flows &flows) {
    const auto it = flows.find(flow_);
    if (it == flows.end())
        return Fail<void>("ui.flow_missing");
    const Id previous = stack_.empty() ? 0 : stack_.back();
    if (action == Action::Back) {
        if (stack_.size() > 1)
            stack_.pop_back();
        else
            stack_.assign(1, it->second.entry);
    } else {
        if (!Find(it->second.screens, screen) || stack_.size() >= 64)
            return Fail<void>("ui.screen_missing_or_budget");
        if (action == Action::Overlay)
            stack_.push_back(screen);
        else
            stack_.assign(1, screen);
    }
    if (previous != stack_.back()) {
        pending_signals_.emplace_back(previous, "OnExit");
        pending_signals_.emplace_back(stack_.back(), "OnEnter");
    }
    for (auto &[id, state] : views_) {
        (void)id;
        state.focus = state.capture = state.hover = state.expanded = 0;
    }
    return foundation::Result<void>::Success();
}

bool Session::Modal(const Flows &flows) const {
    auto it = flows.find(flow_);
    if (it == flows.end() || stack_.empty())
        return false;
    const auto *s = Find(it->second.screens, stack_.back());
    return s && s->modal;
}

foundation::Result<Frame> Session::Present(const Documents &docs, const Flows &flows,
                                           const Reader &reader) {
    const auto flow = flows.find(flow_);
    if (flow == flows.end())
        return Fail<Frame>("ui.flow_missing");
    if (!pending_signals_.empty()) {
        auto dispatched = Signal("", docs, flows, reader);
        if (!dispatched)
            return Fail<Frame>(dispatched.GetError().code);
    }
    Frame out;
    for (auto id : stack_) {
        const auto *screen = Find(flow->second.screens, id);
        if (!screen)
            return Fail<Frame>("ui.screen_missing");
        auto state = views_[screen->document];
        if (id != stack_.back())
            state.focus = state.capture = state.hover = state.expanded = 0;
        auto frame = LayoutDocument(docs, screen->document, reader, state);
        if (!frame)
            return frame;
        out.width = frame.Value().width;
        out.height = frame.Value().height;
        if (out.nodes.size() + frame.Value().nodes.size() > 4096)
            return Fail<Frame>("ui.overlay_budget");
        if (id == stack_.back() && screen->modal && !frame.Value().nodes.empty())
            frame.Value().nodes.front().blocks_input = true;
        out.nodes.insert(out.nodes.end(), frame.Value().nodes.begin(), frame.Value().nodes.end());
    }
    return foundation::Result<Frame>::Success(std::move(out));
}

foundation::Result<void> Session::Signal(std::string_view event, const Documents &docs,
                                         const Flows &flows, const Reader &reader, Id placement) {
    (void)docs;
    auto it = flows.find(flow_);
    if (it == flows.end() || stack_.empty())
        return foundation::Result<void>::Success();
    auto saved = *this;
    if (!event.empty())
        pending_signals_.emplace_back(stack_.back(), std::string(event));
    for (unsigned budget = 0; !pending_signals_.empty(); ++budget) {
        if (budget >= 32) {
            *this = std::move(saved);
            return Fail<void>("ui.flow_transition_budget");
        }
        auto next = std::move(pending_signals_.front());
        pending_signals_.erase(pending_signals_.begin());
        if (next.first != stack_.back() && next.second != "OnExit")
            continue;
        for (const auto &t : it->second.transitions)
            if (t.source == next.first && t.event == next.second &&
                (!t.placement || t.placement == placement)) {
                if (!t.predicate.empty()) {
                    Binding b;
                    b.field = t.predicate;
                    const auto v = reader ? reader(b) : Value{};
                    if (!v.available || (!v.boolean && (!v.numeric || v.number == 0)))
                        continue;
                }
                auto moved = Navigate(t.action, t.target, flows);
                if (!moved) {
                    *this = std::move(saved);
                    return moved;
                }
                break;
            }
    }
    return foundation::Result<void>::Success();
}

foundation::Result<std::vector<Effect>> Session::Dispatch(const Input &input, const Documents &docs,
                                                          const Flows &flows,
                                                          const Reader &reader) {
    if (static_cast<unsigned>(input.type) > 8)
        return Fail<std::vector<Effect>>("ui.input_kind");
    if (input.sequence == 0 || input.sequence <= last_sequence_)
        return Fail<std::vector<Effect>>("ui.input_sequence");
    if (!Finite(input.x) || !Finite(input.y) || !Finite(input.delta) || !Text(input.text))
        return Fail<std::vector<Effect>>("ui.input_invalid");
    last_sequence_ = input.sequence;
    std::vector<Effect> effects;
    auto frame = Present(docs, flows, reader);
    if (!frame)
        return Fail<std::vector<Effect>>(frame.GetError().code);
    if (input.type == Input::Type::Blur || input.type == Input::Type::Cancel) {
        for (auto &[id, v] : views_) {
            (void)id;
            v.capture = v.hover = v.expanded = 0;
            if (input.type == Input::Type::Blur)
                v.focus = 0;
        }
        return foundation::Result<std::vector<Effect>>::Success({});
    }
    const auto fit = flows.find(flow_);
    if (fit == flows.end() || stack_.empty())
        return Fail<std::vector<Effect>>("ui.flow_missing");
    const auto *screen = Find(fit->second.screens, stack_.back());
    if (!screen)
        return Fail<std::vector<Effect>>("ui.screen_missing");
    const auto document = docs.find(screen->document);
    if (document == docs.end())
        return Fail<std::vector<Effect>>("ui.document_missing");
    auto &state = views_[document->first];
    Id hit = HitTest(frame.Value(), input.x, input.y, input.type == Input::Type::Wheel);
    const auto resolve = [&](Id display) -> std::optional<Widget> {
        const auto node =
            std::find_if(frame.Value().nodes.begin(), frame.Value().nodes.end(),
                         [&](const auto &n) {
                             return n.document == document->first && n.widget == display;
                         });
        if (node == frame.Value().nodes.end())
            return {};
        const auto source =
            docs.find(node->source_document ? node->source_document : node->document);
        if (source == docs.end())
            return {};
        const auto *definition =
            Find(source->second.widgets, node->source_widget ? node->source_widget : display);
        if (!definition)
            return {};
        auto expanded = CompileWidget(docs, *definition);
        if (!expanded)
            return {};
        Widget compiled = expanded->value;
        compiled.id = display;
        compiled.enabled = node->enabled;
        compiled.kind = node->kind;
        if (node->instance) {
            const auto *instance = Find(document->second.widgets, node->instance);
            if (!instance)
                return {};
            InstanceParameters(compiled, *instance);
            compiled.parent = node->parent;
        }
        return compiled;
    };
    auto descriptor = resolve(
        input.type == Input::Type::Key || input.type == Input::Type::Text
            ? state.focus
            : ((input.type == Input::Type::Move || input.type == Input::Type::Up) && state.capture
                   ? state.capture
                   : hit));
    const Widget *widget = descriptor ? &*descriptor : nullptr;
    if (!widget && (input.type == Input::Type::Key || input.type == Input::Type::Text))
        state.focus = 0;
    if (widget) {
        const auto effective =
            std::find_if(frame.Value().nodes.begin(), frame.Value().nodes.end(),
                         [&](const auto &n) {
                             return n.document == document->first && n.widget == widget->id;
                         });
        if (effective == frame.Value().nodes.end() || !effective->enabled) {
            widget = nullptr;
            state.focus = 0;
        }
    }
    if (widget && widget->kind == Kind::Input &&
        (input.type == Input::Type::Text || input.type == Input::Type::Key)) {
        if (!widget->binding.field.empty() && !widget->binding.two_way &&
            (input.type == Input::Type::Text || input.key == 8))
            return Fail<std::vector<Effect>>("ui.input_readonly");
        if (!state.text.contains(widget->id)) {
            const auto rendered = std::find_if(frame.Value().nodes.begin(),
                                               frame.Value().nodes.end(), [&](const auto &node) {
                                                   return node.widget == widget->id &&
                                                          node.document == document->first;
                                               });
            state.text[widget->id] =
                rendered == frame.Value().nodes.end() ? widget->text : rendered->text;
            state.original_text[widget->id] = state.text[widget->id];
        }
    }
    if (input.type == Input::Type::Key && (input.key == 9 || input.key == 0x10009)) {
        state.expanded = 0;
        std::vector<Id> focusable;
        for (const auto &n : frame.Value().nodes)
            if (n.document == document->first && n.enabled && Interactive(n.kind) &&
                n.opacity > 0 &&
                std::find(focusable.begin(), focusable.end(), n.widget) == focusable.end())
                focusable.push_back(n.widget);
        if (!focusable.empty()) {
            auto at = std::find(focusable.begin(), focusable.end(), state.focus);
            const auto index =
                at == focusable.end() ? 0 : static_cast<std::size_t>(at - focusable.begin());
            state.focus =
                focusable[at == focusable.end() ? (input.key == 9 ? 0 : focusable.size() - 1)
                                                : (input.key == 9 ? (index + 1) % focusable.size()
                                                                  : (index + focusable.size() - 1) %
                                                                        focusable.size())];
            const auto focused =
                std::find_if(frame.Value().nodes.begin(), frame.Value().nodes.end(),
                             [&](const auto &n) { return n.widget == state.focus; });
            auto ancestor = resolve(state.focus);
            for (unsigned depth = 0; ancestor && focused != frame.Value().nodes.end() && depth < 64;
                 ++depth) {
                ancestor = resolve(ancestor->parent);
                if (!ancestor)
                    break;
                if (ancestor->kind == Kind::Scroll) {
                    const auto viewport =
                        std::find_if(frame.Value().nodes.begin(), frame.Value().nodes.end(),
                                     [&](const auto &n) { return n.widget == ancestor->id; });
                    if (viewport == frame.Value().nodes.end())
                        break;
                    double delta = 0;
                    if (ancestor->image_mode == 1) {
                        if (focused->bounds.x < viewport->bounds.x)
                            delta = focused->bounds.x - viewport->bounds.x;
                        else if (focused->bounds.x + focused->bounds.w >
                                 viewport->bounds.x + viewport->bounds.w)
                            delta = focused->bounds.x + focused->bounds.w - viewport->bounds.x -
                                    viewport->bounds.w;
                    } else {
                        if (focused->bounds.y < viewport->bounds.y)
                            delta = focused->bounds.y - viewport->bounds.y;
                        else if (focused->bounds.y + focused->bounds.h >
                                 viewport->bounds.y + viewport->bounds.h)
                            delta = focused->bounds.y + focused->bounds.h - viewport->bounds.y -
                                    viewport->bounds.h;
                    }
                    state.scroll[ancestor->id] = std::max(0., state.scroll[ancestor->id] + delta);
                }
            }
        }
        return foundation::Result<std::vector<Effect>>::Success({});
    }
    if (input.type == Input::Type::Key && input.key == 27) {
        state.capture = 0;
        if (state.expanded) {
            state.expanded = 0;
            return foundation::Result<std::vector<Effect>>::Success({});
        }
        if (widget && widget->kind == Kind::Input) {
            if (auto at = state.original_text.find(widget->id); at != state.original_text.end())
                state.text[widget->id] = at->second;
            state.focus = 0;
            return foundation::Result<std::vector<Effect>>::Success({});
        }
        auto back = Navigate(Action::Back, 0, flows);
        if (!back)
            return Fail<std::vector<Effect>>(back.GetError().code);
        return foundation::Result<std::vector<Effect>>::Success({});
    }
    if (input.type == Input::Type::Move)
        state.hover = hit;
    if (input.type == Input::Type::Down) {
        state.capture = hit;
        state.focus = widget && Interactive(widget->kind) ? hit : 0;
        if (widget && widget->kind == Kind::Input) {
            auto current = state.text.find(widget->id);
            if (current == state.text.end()) {
                std::string value = widget->text;
                if (!widget->binding.field.empty() && reader) {
                    const auto bound = reader(widget->binding);
                    if (bound.available)
                        value = bound.text;
                }
                current = state.text.emplace(widget->id, std::move(value)).first;
            }
            state.original_text[widget->id] = current->second;
        }
        if (!widget || widget->kind != Kind::Dropdown)
            state.expanded = 0;
    }
    if (input.type == Input::Type::Wheel) {
        auto ancestor = descriptor;
        for (std::size_t depth = 0; ancestor && depth < 64; ++depth) {
            if (ancestor->kind == Kind::Scroll) {
                const auto viewport =
                    std::find_if(frame.Value().nodes.begin(), frame.Value().nodes.end(),
                                 [&](const auto &n) { return n.widget == ancestor->id; });
                double extent = 0;
                if (viewport != frame.Value().nodes.end())
                    for (const auto &n : frame.Value().nodes)
                        if (n.parent == ancestor->id) {
                            extent =
                                std::max(extent,
                                         ancestor->image_mode == 1
                                             ? n.bounds.x + n.bounds.w - viewport->bounds.x +
                                                   state.scroll[ancestor->id] - viewport->bounds.w
                                             : n.bounds.y + n.bounds.h - viewport->bounds.y +
                                                   state.scroll[ancestor->id] - viewport->bounds.h);
                        }
                state.scroll[ancestor->id] =
                    std::clamp(state.scroll[ancestor->id] - input.delta * 30, 0.,
                               std::max(0., extent));
                break;
            }
            ancestor = resolve(ancestor->parent);
        }
    }
    bool activate =
        widget && widget->enabled &&
        ((widget->kind != Kind::Input && input.type == Input::Type::Up && state.capture == hit) ||
         (input.type == Input::Type::Key &&
          (input.key == 13 || (input.key == 32 && widget->kind != Kind::Input))));
    if (widget && widget->kind == Kind::Dropdown && widget->enabled) {
        const auto choices = Options(widget->options);
        if (input.type == Input::Type::Key && (input.key == 38 || input.key == 40) &&
            !choices.empty()) {
            auto [it, created] = state.values.emplace(widget->id, widget->value);
            (void)created;
            it->second =
                std::fmod(it->second +
                              (input.key == 40 ? 1 : static_cast<double>(choices.size()) - 1),
                          static_cast<double>(choices.size()));
            state.expanded = widget->id;
            activate = true;
        } else if (activate) {
            if (state.expanded != widget->id) {
                state.expanded = widget->id;
                activate = false;
            } else {
                const auto option = std::find_if(frame.Value().nodes.begin(),
                                                 frame.Value().nodes.end(), [&](const auto &n) {
                                                     return n.widget == widget->id &&
                                                            n.kind == Kind::Button &&
                                                            Inside(n.bounds, input.x, input.y);
                                                 });
                if (option != frame.Value().nodes.end())
                    state.values[widget->id] = option->value;
                else if (input.type != Input::Type::Key)
                    activate = false;
                state.expanded = 0;
            }
        }
    }
    if (widget && widget->kind == Kind::Input && input.type == Input::Type::Text) {
        auto [at, created] = state.text.emplace(widget->id, widget->text);
        (void)created;
        if (at->second.size() + input.text.size() <= widget->max_length)
            at->second += input.text;
    }
    if (widget && widget->kind == Kind::Input && input.type == Input::Type::Key && input.key == 8) {
        auto &text = state.text[widget->id];
        if (!text.empty()) {
            std::size_t at = text.size() - 1;
            while (at > 0 && (static_cast<unsigned char>(text[at]) & 0xc0u) == 0x80)
                --at;
            text.resize(at);
        }
    }
    if (widget && widget->kind == Kind::Slider &&
        ((input.type == Input::Type::Move && state.capture == widget->id) ||
         input.type == Input::Type::Down ||
         (input.type == Input::Type::Key && (input.key == 37 || input.key == 39)))) {
        const auto node =
            std::find_if(frame.Value().nodes.begin(), frame.Value().nodes.end(),
                         [&](const auto &n) {
                             return n.document == document->first && n.widget == widget->id;
                         });
        if (node != frame.Value().nodes.end()) {
            double v = node->value;
            if (input.type == Input::Type::Key) {
                const auto at = state.values.find(widget->id);
                if (at != state.values.end())
                    v = at->second;
                v += input.key == 37 ? -widget->step : widget->step;
            } else
                v = widget->minimum +
                    (widget->maximum - widget->minimum) *
                        std::clamp((input.x - node->bounds.x) / std::max(1., node->bounds.w), 0.,
                                   1.);
            state.values[widget->id] =
                std::clamp(std::round((v - widget->minimum) / widget->step) * widget->step +
                               widget->minimum,
                           widget->minimum, widget->maximum);
            activate = true;
        }
    }
    if (widget && activate) {
        if (widget->kind == Kind::Checkbox) {
            const auto current =
                std::find_if(frame.Value().nodes.begin(), frame.Value().nodes.end(),
                             [&](const auto &n) { return n.widget == widget->id; });
            auto [it, inserted] =
                state.values.emplace(widget->id, current == frame.Value().nodes.end()
                                                     ? widget->value
                                                     : current->value);
            (void)inserted;
            it->second = it->second == 0 ? 1 : 0;
        }
        Effect effect;
        effect.document = document->first;
        effect.widget = widget->id;
        effect.target = widget->target;
        if (widget->binding.two_way) {
            effect.write = widget->binding;
            effect.value.available = true;
            effect.value.numeric = widget->kind != Kind::Input;
            effect.value.number =
                state.values.contains(widget->id) ? state.values[widget->id] : widget->value;
            effect.value.boolean = effect.value.number != 0;
            effect.value.text =
                state.text.contains(widget->id) ? state.text[widget->id] : widget->text;
        }
        effects.push_back(effect);
        if (widget->kind == Kind::Input)
            state.original_text[widget->id] = state.text[widget->id];
        if (effect.target.action == Action::Signal) {
            auto signalled =
                Signal(effect.target.event, docs, flows, reader, effect.target.placement);
            if (!signalled)
                return Fail<std::vector<Effect>>(signalled.GetError().code);
        }
        if (effect.target.action == Action::Screen || effect.target.action == Action::Overlay ||
            effect.target.action == Action::Back) {
            auto moved = Navigate(effect.target.action, effect.target.screen, flows);
            if (!moved)
                return Fail<std::vector<Effect>>(moved.GetError().code);
        }
        auto signalled = Signal("ButtonClick:" + std::to_string(widget->id), docs, flows, reader);
        if (!signalled)
            return Fail<std::vector<Effect>>(signalled.GetError().code);
    }
    if (input.type == Input::Type::Up)
        state.capture = 0;
    return foundation::Result<std::vector<Effect>>::Success(std::move(effects));
}
} // namespace epidemic::game::composition::ui
