#pragma once
#include "Epidemic/Foundation/result.h"
#include <array>
#include <cstdint>
#include <functional>
#include <map>
#include <span>
#include <string>
#include <string_view>
#include <vector>

namespace epidemic::game::composition::ui {
// All IDs below are document-scoped authoring identities, never runtime handles.
using Id = std::uint64_t;
enum class Kind : std::uint8_t {
    Canvas,
    Panel,
    Text,
    Image,
    Button,
    Progress,
    Slider,
    Checkbox,
    Dropdown,
    Input,
    Scroll,
    Horizontal,
    Vertical,
    Grid,
    Reusable
};
enum class Action : std::uint8_t {
    None,
    Screen,
    Overlay,
    Back,
    Pause,
    Resume,
    Restart,
    Quit,
    Event,
    Operation,
    Purchase,
    Signal
};

struct Rect {
    double x = 0, y = 0, w = 0, h = 0;
    bool operator==(const Rect &) const = default;
};

struct Layout {
    double x = 0, y = 0, w = 200, h = 40, ax = 0, ay = 0, bx = 0, by = 0, px = 0, py = 0;
    double min_w = 0, min_h = 0, max_w = 16384, max_h = 16384, rotation = 0, padding = 8,
           spacing = 8;
    std::uint64_t columns = 2, mode = 0; // fixed/stretch/content; anchors also support stretch.
    bool operator==(const Layout &) const = default;
};

struct Binding {
    Id placement = 0, component = 0, part = 0;
    std::string field;
    bool two_way = false;
    Id node = 0;
    bool operator==(const Binding &) const = default;
};

struct Target {
    Action action = Action::None;
    Id screen = 0, placement = 0, asset = 0;
    std::string event;
    std::int64_t argument = 0;
    bool operator==(const Target &) const = default;
};

struct Style {
    Id id = 0, parent = 0, font = 0, image = 0;
    std::string name;
    std::uint64_t background = 0xff24262b, foreground = 0xffeeeeef, border = 0xff575964,
                  hover = 0xff45404f, pressed = 0xff655378, disabled = 0xff45454a,
                  focus = 0xffbd9ce6;
    double font_size = 20, radius = 4, padding = 8, spacing = 8;
    bool operator==(const Style &) const = default;
};

struct Widget {
    Id id = 0, parent = 0, style = 0, image = 0, region = 0, font = 0, template_document = 0,
       template_widget = 0;
    Kind kind = Kind::Panel;
    std::string name, text, options, accessibility, localization;
    std::int64_t order = 0;
    bool visible = true, enabled = true, clip = false, blocks_input = false, style_override = false;
    Layout layout;
    Style appearance;
    Binding binding;
    Target target;
    double minimum = 0, maximum = 100, value = 0, step = 1, opacity = 1;
    std::uint64_t image_mode = 0, text_align = 0, text_overflow = 0, max_length = 256;
    Binding maximum_binding;
    std::uint64_t binding_target = 0; // Auto/Text/Value/Visible/Enabled
    std::uint64_t overrides = 0;
    bool operator==(const Widget &) const = default;
};

struct Document {
    std::uint64_t version = 1;
    Id id = 0, root = 0;
    double width = 1920, height = 1080, safe_area = 0;
    std::vector<Widget> widgets;
    std::vector<Style> styles;
    bool operator==(const Document &) const = default;
};

struct Screen {
    Id id = 0, document = 0;
    std::string name;
    double x = 0, y = 0;
    bool modal = false;
    bool operator==(const Screen &) const = default;
};

struct Transition {
    Id id = 0, source = 0, target = 0, widget = 0;
    std::string event, predicate;
    Action action = Action::Screen;
    Id placement = 0;
    bool operator==(const Transition &) const = default;
};

struct Flow {
    std::uint64_t version = 1;
    Id id = 0, entry = 0;
    std::vector<Screen> screens;
    std::vector<Transition> transitions;
    bool operator==(const Flow &) const = default;
};

using Documents = std::map<Id, Document>;
using Flows = std::map<Id, Flow>;

struct Diagnostic {
    Id document = 0, widget = 0;
    std::string code;
    bool warning = false;
};

[[nodiscard]] foundation::Result<void> Validate(const Document &document);
[[nodiscard]] foundation::Result<void> Validate(const Flow &flow);
[[nodiscard]] std::vector<Diagnostic> References(const Documents &, const Flows &);
[[nodiscard]] foundation::Result<std::string> Encode(const Document &);
[[nodiscard]] foundation::Result<std::string> Encode(const Flow &);
[[nodiscard]] foundation::Result<Document> DecodeDocument(std::string_view);
[[nodiscard]] foundation::Result<Flow> DecodeFlow(std::string_view);

struct Value {
    std::string text;
    double number = 0;
    bool numeric = false, boolean = false, available = false;
};

using Reader = std::function<Value(const Binding &)>;

struct Node {
    Id document = 0, widget = 0;
    Kind kind = Kind::Panel;
    Rect bounds, clip;
    Style style;
    std::string text, problem;
    Id image = 0, region = 0, font = 0;
    double value = 0, minimum = 0, maximum = 100, opacity = 1, rotation = 0;
    bool enabled = true, focused = false, hovered = false, pressed = false;
    std::uint64_t image_mode = 0, text_align = 0, text_overflow = 0;
    bool blocks_input = false;
    Id source_document = 0, source_widget = 0, instance = 0;
    Id parent = 0;
};

struct Resource {
    Id id = 0, region = 0;
    std::string key;
    bool font = false;
    Rect crop;
};

struct Frame {
    std::uint64_t version = 1, session = 0, tick = 0, revision = 0;
    double width = 1920, height = 1080;
    bool mock = false, partial = false;
    std::vector<Node> nodes;
    std::vector<Resource> resources;
};

[[nodiscard]] foundation::Result<std::string> EncodeFrame(const Frame &);
[[nodiscard]] foundation::Result<Frame> DecodeFrame(std::string_view);

struct ViewState {
    Id focus = 0, hover = 0, capture = 0, expanded = 0;
    std::map<Id, double> values, scroll;
    std::map<Id, std::string> text;
    std::map<Id, std::string> original_text;
    std::map<Id, std::string> problems;
};

[[nodiscard]] foundation::Result<Frame> LayoutDocument(const Documents &, Id,
                                                       const Reader &reader = {},
                                                       const ViewState &state = {},
                                                       bool mock = false);
[[nodiscard]] Id HitTest(const Frame &, double x, double y, bool decorative = false);

struct Input {
    enum class Type : std::uint8_t { Move, Down, Up, Key, Text, Wheel, Blur, Cancel, KeyUp };
    Type type = Type::Move;
    double x = 0, y = 0, delta = 0;
    std::uint32_t key = 0;
    std::string text;
    std::uint64_t sequence = 0;
};

struct Effect {
    Id document = 0, widget = 0;
    Target target;
    Binding write;
    Value value;
};

// No clock/Entity store/VM: state contains only presentation interaction and flow stack.
class Session final {
  public:
    void Reset();
    [[nodiscard]] foundation::Result<void> Start(Id flow, const Flows &);
    [[nodiscard]] foundation::Result<void> Navigate(Action, Id, const Flows &);
    [[nodiscard]] foundation::Result<Frame> Present(const Documents &, const Flows &,
                                                    const Reader &);
    [[nodiscard]] foundation::Result<std::vector<Effect>> Dispatch(const Input &, const Documents &,
                                                                   const Flows &, const Reader &);
    [[nodiscard]] foundation::Result<void> Signal(std::string_view, const Documents &,
                                                  const Flows &, const Reader &, Id placement = 0);

    void Complete(const Effect &effect, std::string reason) {
        auto &view = views_[effect.document];
        if (effect.write.two_way) {
            view.values.erase(effect.widget);
            view.text.erase(effect.widget);
            view.original_text.erase(effect.widget);
        }
        view.problems[effect.widget] = std::move(reason);
    }

    [[nodiscard]] bool Modal(const Flows &) const;

    [[nodiscard]] Id FlowId() const {
        return flow_;
    }

  private:
    Id flow_ = 0;
    std::vector<Id> stack_;
    std::map<Id, ViewState> views_;
    std::uint64_t last_sequence_ = 0;
    std::vector<std::pair<Id, std::string>> pending_signals_;
};

[[nodiscard]] Document Empty(Id id);
[[nodiscard]] Flow EmptyFlow(Id id);
} // namespace epidemic::game::composition::ui
