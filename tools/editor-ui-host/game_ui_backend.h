// Included in Backend: private presentation adapter; EditorProject is the data owner.
std::uint64_t ui_document_ = 0;
bool ui_mock_ = true;
std::vector<epidemic::game::composition::ui::Widget> ui_clipboard_;
std::vector<epidemic::game::composition::ui::Style> ui_clipboard_styles_;
std::uint64_t ui_cut_document_ = 0, ui_cut_revision_ = 0, ui_clipboard_project_ = 0;

std::uint64_t UiId() {
    return Id::FromString("editor.ui." + DocumentNonce()).Raw();
}

static std::vector<std::uint64_t> UiIds(std::string_view text) {
    std::vector<std::uint64_t> ids;
    std::istringstream in{std::string(text)};
    for (std::string item; std::getline(in, item, ',');) {
        if (ids.size() >= 512)
            throw std::runtime_error("ui.selection_limit");
        ids.push_back(Numeric(item));
    }
    return ids;
}

static std::vector<double> UiNumbers(std::string_view text, std::size_t count) {
    std::vector<double> values;
    std::istringstream in{std::string(text)};
    for (std::string item; std::getline(in, item, ',');)
        values.push_back(Real(item));
    if (values.size() != count)
        throw std::runtime_error("ui.property_arguments");
    return values;
}

mutable std::uint64_t ui_resource_session_ = 0;
mutable std::map<std::pair<std::uint64_t, std::uint64_t>, epidemic::game::composition::ui::Resource>
    ui_runtime_resources_;

void UiResources(epidemic::game::composition::ui::Frame &frame) const {
    namespace u = epidemic::game::composition::ui;
    const auto *folder = workspace_->Folder();
    if (!folder)
        return;
    if (frame.session != ui_resource_session_ && frame.session) {
        ui_resource_session_ = frame.session;
        ui_runtime_resources_.clear();
    }
    std::set<std::pair<std::uint64_t, std::uint64_t>> seen;
    for (auto &node : frame.nodes)
        for (const auto &[asset, region, font] :
             std::array<std::tuple<std::uint64_t, std::uint64_t, bool>, 2>{
                 {{node.image, node.region, false}, {node.font, 0, true}}}) {
            if (!asset || !seen.insert({asset, region}).second)
                continue;
            if (frame.session) {
                const auto frozen = ui_runtime_resources_.find({asset, region});
                if (frozen != ui_runtime_resources_.end()) {
                    frame.resources.push_back(frozen->second);
                    continue;
                }
            }
            const auto &sources = folder->Sources();
            const auto at = std::find_if(sources.begin(), sources.end(), [&](const auto &s) {
                return s.id.Raw() == asset && !s.IsTrashed();
            });
            if (at == sources.end() || at->cooked_key.empty()) {
                node.problem = font ? "ui.font_missing" : "ui.image_missing";
                continue;
            }
            if (font ? at->type != rt::AssetType{Id::FromString("epidemic.font.sfnt")}
                     : !ed::IsImportedTexture(at->type)) {
                node.problem = "ui.asset_type";
                continue;
            }
            u::Resource resource{asset, region, at->cooked_key, font, {}};
            if (region) {
                bool found = false;
                for (const auto &sheet : folder->SpriteSheets())
                    if (sheet.texture.Raw() == asset)
                        for (const auto &r : sheet.regions)
                            if (r.id == region && !r.missing) {
                                resource.crop = {static_cast<double>(r.x), static_cast<double>(r.y),
                                                 static_cast<double>(r.width),
                                                 static_cast<double>(r.height)};
                                found = true;
                            }
                if (!found) {
                    node.problem = "ui.region_missing";
                    continue;
                }
            }
            if (frame.session)
                ui_runtime_resources_[{asset, region}] = resource;
            frame.resources.push_back(std::move(resource));
        }
}

void UiPrepareResources(bool pin) const {
    namespace u = epidemic::game::composition::ui;
    if (!workspace_->Project())
        return;
    u::Frame resources;
    if (pin && workspace_->Session())
        resources.session = workspace_->Session()->Id();
    for (const auto &doc : workspace_->Project()->Snapshot()->definition.documents)
        if (const auto *ui = std::get_if<u::Document>(&doc.data)) {
            for (const auto &widget : ui->widgets) {
                u::Node node;
                node.document = ui->id;
                node.widget = widget.id;
                node.image = widget.image;
                node.region = widget.region;
                node.font = widget.font;
                resources.nodes.push_back(node);
                if (widget.style_override) {
                    node.image = widget.appearance.image;
                    node.font = widget.appearance.font;
                    node.region = 0;
                    resources.nodes.push_back(node);
                }
            }
            for (const auto &style : ui->styles) {
                u::Node node;
                node.document = ui->id;
                node.widget = style.id;
                node.image = style.image;
                node.font = style.font;
                resources.nodes.push_back(node);
            }
        }
    UiResources(resources);
    for (const auto &node : resources.nodes)
        if (!node.problem.empty())
            throw std::runtime_error(node.problem + " document=" + std::to_string(node.document) +
                                     " widget=" + std::to_string(node.widget));
}

struct UiPropertyValue {
    std::string_view key, value;
};

void UiProperty(epidemic::game::composition::ui::Widget &w, UiPropertyValue property) {
    const auto [key, value] = property;
    if (!w.style_override && (key == "fontSize" || key == "radius" || key == "background" ||
                              key == "foreground" || key == "border" || key == "hover" ||
                              key == "pressed" || key == "disabled" || key == "focus")) {
        namespace ui = epidemic::game::composition::ui;
        ui::Documents documents;
        for (const auto &doc : workspace_->Project()->Snapshot()->definition.documents)
            if (const auto *model = std::get_if<ui::Document>(&doc.data))
                documents.emplace(doc.id.Raw(), *model);
        if (auto model = documents.find(ui_document_); model != documents.end())
            for (auto &widget : model->second.widgets)
                if (widget.id == w.id)
                    widget = w;
        auto frame = ui::LayoutDocument(documents, ui_document_);
        if (frame)
            for (const auto &node : frame.Value().nodes)
                if (node.widget == w.id && !node.instance) {
                    w.appearance = node.style;
                    break;
                }
    }
    namespace u = epidemic::game::composition::ui;
    if (key == "options")
        w.overrides |= 256u;
    if (key == "maxLength")
        w.overrides |= 512u;
    if (key == "textAlign")
        w.overrides |= 1024u;
    if (key == "textOverflow")
        w.overrides |= 2048u;
    if (key == "imageMode")
        w.overrides |= 4096u;
    if (key == "text")
        w.overrides |= 1u;
    if (key == "image")
        w.overrides |= 2u;
    if (key == "font")
        w.overrides |= 4u;
    if (key == "minimum" || key == "maximum" || key == "value" || key == "step")
        w.overrides |= 8u;
    if (key == "padding" || key == "spacing")
        w.overrides |= 128u;
    if (key == "binding" || key == "clearBinding" || key == "maximumBinding" ||
        key == "bindingTarget")
        w.overrides |= 16u;
    if (key == "visible" || key == "enabled" || key == "opacity")
        w.overrides |= 64u;
    if (key == "action" || key == "targetScreen" || key == "targetPlacement" ||
        key == "targetPrefab" || key == "event" || key == "argument")
        w.overrides |= 32u;
    const std::array<std::pair<std::string_view, double *>, 24> reals{
        {{"x", &w.layout.x},
         {"y", &w.layout.y},
         {"width", &w.layout.w},
         {"height", &w.layout.h},
         {"anchorMinX", &w.layout.ax},
         {"anchorMinY", &w.layout.ay},
         {"anchorMaxX", &w.layout.bx},
         {"anchorMaxY", &w.layout.by},
         {"pivotX", &w.layout.px},
         {"pivotY", &w.layout.py},
         {"minWidth", &w.layout.min_w},
         {"minHeight", &w.layout.min_h},
         {"maxWidth", &w.layout.max_w},
         {"maxHeight", &w.layout.max_h},
         {"rotation", &w.layout.rotation},
         {"padding", &w.layout.padding},
         {"spacing", &w.layout.spacing},
         {"minimum", &w.minimum},
         {"maximum", &w.maximum},
         {"value", &w.value},
         {"step", &w.step},
         {"opacity", &w.opacity},
         {"fontSize", &w.appearance.font_size},
         {"radius", &w.appearance.radius}}};
    for (const auto &[name, field] : reals)
        if (key == name && field) {
            *field = Real(value);
            if (key == "fontSize" || key == "radius")
                w.style_override = true;
            return;
        }
    const std::array<std::pair<std::string_view, std::uint64_t *>, 21> integers{
        {{"style", &w.style},
         {"image", &w.image},
         {"region", &w.region},
         {"font", &w.font},
         {"templateDocument", &w.template_document},
         {"templateWidget", &w.template_widget},
         {"columns", &w.layout.columns},
         {"sizeMode", &w.layout.mode},
         {"imageMode", &w.image_mode},
         {"textAlign", &w.text_align},
         {"textOverflow", &w.text_overflow},
         {"maxLength", &w.max_length},
         {"background", &w.appearance.background},
         {"foreground", &w.appearance.foreground},
         {"border", &w.appearance.border},
         {"hover", &w.appearance.hover},
         {"pressed", &w.appearance.pressed},
         {"disabled", &w.appearance.disabled},
         {"focus", &w.appearance.focus},
         {"targetScreen", &w.target.screen},
         {"targetPrefab", &w.target.asset}}};
    for (const auto &[name, field] : integers)
        if (key == name) {
            std::uint64_t number = 0;
            if (value.starts_with("#")) {
                const auto parse =
                    std::from_chars(value.data() + 1, value.data() + value.size(), number, 16);
                if (parse.ec != std::errc{} || parse.ptr != value.data() + value.size())
                    throw std::runtime_error("ui.color");
            } else
                number = Numeric(value);
            if ((key == "font" || key == "image") && number) {
                const auto *folder = workspace_->Folder();
                if (!folder)
                    throw std::runtime_error("ui.asset_folder_required");
                const auto &sources = folder->Sources();
                const auto at = std::find_if(sources.begin(), sources.end(), [&](const auto &s) {
                    return s.id.Raw() == number && !s.IsTrashed();
                });
                if (at == sources.end() ||
                    (key == "image"
                         ? !ed::IsImportedTexture(at->type)
                         : at->type != rt::AssetType{Id::FromString("epidemic.font.sfnt")}))
                    throw std::runtime_error("ui.asset_type");
            }
            if (key == "sizeMode" && number == 1 && w.layout.mode != 1) {
                w.layout.w = 0;
                w.layout.h = 0;
            }
            *field = number;
            if (key == "background" || key == "foreground" || key == "border" || key == "hover" ||
                key == "pressed" || key == "disabled" || key == "focus")
                w.style_override = true;
            return;
        }
    const std::array<std::pair<std::string_view, bool *>, 6> flags{
        {{"visible", &w.visible},
         {"enabled", &w.enabled},
         {"clip", &w.clip},
         {"blocksInput", &w.blocks_input},
         {"styleOverride", &w.style_override},
         {"twoWay", &w.binding.two_way}}};
    for (const auto &[name, field] : flags)
        if (key == name && field) {
            if (value != "0" && value != "1")
                throw std::runtime_error("ui.bool");
            *field = value == "1";
            return;
        }
    if (key == "name")
        w.name = value;
    else if (key == "text")
        w.text = value;
    else if (key == "options") {
        w.options = value;
        std::replace(w.options.begin(), w.options.end(), '|', '\n');
    } else if (key == "accessibility")
        w.accessibility = value;
    else if (key == "localization")
        w.localization = value;
    else if (key == "order")
        w.order = static_cast<std::int64_t>(Numeric(value));
    else if (key == "parent")
        w.parent = Numeric(value);
    else if (key == "action") {
        const auto n = Numeric(value);
        if (n > 11)
            throw std::runtime_error("ui.action");
        w.target.action = static_cast<u::Action>(n);
    } else if (key == "targetPlacement")
        w.target.placement = Numeric(value);
    else if (key == "event")
        w.target.event = value;
    else if (key == "argument") {
        std::int64_t n = 0;
        const auto result = std::from_chars(value.data(), value.data() + value.size(), n);
        if (result.ec != std::errc{} || result.ptr != value.data() + value.size())
            throw std::runtime_error("ui.argument");
        w.target.argument = n;
    } else if (key == "binding") {
        const auto split = value.find(':');
        if (split == std::string_view::npos)
            throw std::runtime_error("ui.binding");
        const auto ids = UiIds(value.substr(0, split));
        if (ids.size() != 4)
            throw std::runtime_error("ui.binding");
        w.binding.placement = ids[0];
        w.binding.node = ids[1];
        w.binding.component = ids[2];
        w.binding.part = ids[3];
        w.binding.field = value.substr(split + 1);
    } else if (key == "maximumBinding") {
        const auto split = value.find(':');
        if (split == std::string_view::npos)
            throw std::runtime_error("ui.binding");
        const auto ids = UiIds(value.substr(0, split));
        if (ids.size() != 4)
            throw std::runtime_error("ui.binding");
        w.maximum_binding = {ids[0], ids[2], ids[3], std::string(value.substr(split + 1)),
                             false,  ids[1]};
    } else if (key == "bindingTarget")
        w.binding_target = Numeric(value);
    else if (key == "clearBinding")
        w.binding = {};
    else
        throw std::runtime_error("ui.property_unknown");
}

static void UiReparent(epidemic::game::composition::ui::Widget &widget, std::uint64_t parent,
                       const epidemic::game::composition::ui::Frame &frame) {
    namespace u = epidemic::game::composition::ui;
    const auto node = [&](std::uint64_t id) -> const u::Node & {
        const auto at = std::find_if(frame.nodes.begin(), frame.nodes.end(),
                                     [&](const auto &n) { return n.widget == id && !n.instance; });
        if (at == frame.nodes.end())
            throw std::runtime_error("ui.widget_missing");
        return *at;
    };
    const auto &source = node(widget.id), &target = node(parent);
    const double padding = target.kind == u::Kind::Canvas ? 0 : target.style.padding;
    const double a = -target.rotation * 3.14159265358979323846 / 180.,
                 cx = target.bounds.x + target.bounds.w / 2,
                 cy = target.bounds.y + target.bounds.h / 2,
                 dx = source.bounds.x + source.bounds.w / 2 - cx,
                 dy = source.bounds.y + source.bounds.h / 2 - cy;
    widget.parent = parent;
    widget.layout.mode = 0;
    widget.layout.ax = widget.layout.ay = widget.layout.bx = widget.layout.by = widget.layout.px =
        widget.layout.py = 0;
    widget.layout.x =
        cx + dx * std::cos(a) - dy * std::sin(a) - target.bounds.x - padding - source.bounds.w / 2;
    widget.layout.y =
        cy + dx * std::sin(a) + dy * std::cos(a) - target.bounds.y - padding - source.bounds.h / 2;
    widget.layout.w = source.bounds.w;
    widget.layout.h = source.bounds.h;
    widget.layout.rotation = source.rotation - target.rotation;
}

void UiCommand(const std::vector<std::string> &args, std::uint64_t revision) {
    namespace u = epidemic::game::composition::ui;
    if (args.empty())
        throw std::runtime_error("ui.arguments");
    const auto &action = args[0];
    if (action == "input") {
        if (args.size() != 7 || !workspace_->Session() ||
            workspace_->Session()->Id() != Numeric(args[1]))
            throw std::runtime_error("runtime.stale_session");
        const auto kind = Numeric(args[2]);
        if (kind > 8)
            throw std::runtime_error("ui.input_kind");
        const auto coordinates = UiNumbers(args[3], 3);
        u::Input input;
        input.type = static_cast<u::Input::Type>(kind);
        input.x = coordinates[0];
        input.y = coordinates[1];
        input.delta = coordinates[2];
        input.key = static_cast<std::uint32_t>(Numeric(args[4]));
        input.text = args[5];
        input.sequence = Numeric(args[6]);
        auto *session = workspace_->Session();
        bool keyboard_consumed = true;
        if (kind == 3) {
            auto frame = session->UiFrame();
            Require(frame);
            const auto focused =
                std::find_if(frame.Value().nodes.begin(), frame.Value().nodes.end(),
                             [](const auto &node) { return node.focused; });
            keyboard_consumed =
                session->UiModal() || input.key == 9 || input.key == 0x10009 || input.key == 27 ||
                (focused != frame.Value().nodes.end() &&
                 (focused->kind == u::Kind::Input || input.key == 13 || input.key == 32 ||
                  input.key == 37 || input.key == 38 || input.key == 39 || input.key == 40));
            if (keyboard_consumed &&
                (input.key == 9 || input.key == 0x10009 || input.key == 27 ||
                 (focused != frame.Value().nodes.end() && focused->kind == u::Kind::Input)))
                Require(session->SetKey(0, false));
        }
        const auto effect = session->UiInput(input);

        Require(effect);
        if (kind == 8 && input.key > 0 && input.key <= 255)
            Require(session->SetKey(static_cast<std::uint16_t>(input.key), false));
        if (kind == 3 && !keyboard_consumed && input.key > 0 && input.key <= 255 &&
            session->RuntimeSnapshot().phase == ed::PlayPhase::Running)
            Require(session->SetKey(static_cast<std::uint16_t>(input.key), true));
        if (kind == 6 || kind == 7)
            Require(session->SetKey(0, false));
        if (effect.Value() == u::Action::Restart) {
            Require(workspace_->Stop());
            StopScripts();
            StartPlay();
        }
        if (effect.Value() == u::Action::Quit) {
            Require(workspace_->Stop());
            StopScripts();
        }
        return;
    }
    if (action != "inspect") {
        CheckWrite({generation_, revision});
        if (workspace_->Session() && workspace_->Session()->IsPlaying())
            throw std::runtime_error("ui.playing_readonly");
    }
    if (action == "starter") {
        std::uint64_t sprite = 0;
        if (const auto *folder = workspace_->Folder())
            for (const auto &source : folder->Sources())
                if (ed::IsImportedTexture(source.type) && !source.IsTrashed() &&
                    !source.cooked_key.empty()) {
                    sprite = source.id.Raw();
                    break;
                }
        auto generated =
            ex::UiStarter(*workspace_->Project()->Snapshot(), [this] { return UiId(); }, sprite);
        const auto flow = generated.second;
        const auto font = args.size() > 1 ? Numeric(args[1]) : 0;
        if (font)
            for (auto &command : generated.first)
                if (auto *create = std::get_if<ed::CreateDocument>(&command))
                    if (auto *ui = std::get_if<u::Document>(&create->document.data))
                        for (auto &widget : ui->widgets)
                            widget.font = font;
        Require(workspace_->Execute(std::move(generated.first), revision));
        ui_document_ = flow.Raw();
        (void)workspace_->Select({flow, ed::UiElement::Document, 0});
        ++selection_revision_;
        return;
    }
    if (args.size() < 2)
        throw std::runtime_error("ui.arguments");
    ui_document_ = Numeric(args[1]);
    const auto document = Asset(ui_document_);
    const auto *source =
        workspace_->Project() ? workspace_->Project()->Snapshot()->Find(document) : nullptr;
    if (!source)
        throw std::runtime_error("ui.document_missing");
    if (action == "inspect") {
        if (args.size() == 3)
            ui_mock_ = args[2] == "mock";
        return;
    }
    CheckWrite({generation_, revision});
    if (action == "use") {
        Require(workspace_->Execute({ed::SetEntryUiFlow{document}}, revision));
        return;
    }
    if (source->Kind() == ed::DocumentKind::UiFlow) {
        auto flow = std::get<u::Flow>(source->data);
        if (action == "screen") {
            if (args.size() != 5)
                throw std::runtime_error("ui.arguments");
            u::Screen screen;
            screen.id = UiId();
            screen.document = Numeric(args[2]);
            screen.name = args[3];
            screen.x = 100 + 260 * static_cast<double>(flow.screens.size());
            screen.y = 100;
            screen.modal = args[4] == "1";
            flow.screens.push_back(screen);
            if (!flow.entry)
                flow.entry = screen.id;
        } else if (action == "entry") {
            flow.entry = Numeric(args.at(2));
        } else if (action == "screen-set") {
            auto at = std::find_if(flow.screens.begin(), flow.screens.end(),
                                   [&](const auto &s) { return s.id == Numeric(args.at(2)); });
            if (at == flow.screens.end())
                throw std::runtime_error("ui.screen_missing");
            const auto &key = args.at(3);
            if (key == "name")
                at->name = args.at(4);
            else if (key == "document")
                at->document = Numeric(args.at(4));
            else if (key == "modal")
                at->modal = args.at(4) == "1";
            else if (key == "position") {
                const auto xy = UiNumbers(args.at(4), 2);
                at->x = xy[0];
                at->y = xy[1];
            } else
                throw std::runtime_error("ui.property_unknown");
        } else if (action == "transition") {
            if (args.size() != 8)
                throw std::runtime_error("ui.arguments");
            u::Transition transition;
            transition.id = UiId();
            transition.source = Numeric(args[2]);
            transition.target = Numeric(args[3]);
            transition.event = args[4];
            transition.action = static_cast<u::Action>(Numeric(args[5]));
            transition.predicate = args[6];
            const auto scope = UiIds(args[7]);
            if (scope.empty() || scope.size() > 2)
                throw std::runtime_error("ui.transition_scope");
            transition.widget = scope[0];
            transition.placement = scope.size() == 2 ? scope[1] : 0;
            flow.transitions.push_back(std::move(transition));
        } else if (action == "delete") {
            const auto ids = UiIds(args.at(2));
            std::erase_if(flow.screens, [&](const auto &s) {
                return std::find(ids.begin(), ids.end(), s.id) != ids.end();
            });
            std::erase_if(flow.transitions, [&](const auto &t) {
                return std::find(ids.begin(), ids.end(), t.id) != ids.end() ||
                       std::find(ids.begin(), ids.end(), t.source) != ids.end() ||
                       std::find(ids.begin(), ids.end(), t.target) != ids.end();
            });
            if (std::none_of(flow.screens.begin(), flow.screens.end(),
                             [&](const auto &s) { return s.id == flow.entry; }))
                flow.entry = flow.screens.empty() ? 0 : flow.screens.front().id;
        } else
            throw std::runtime_error("ui.flow_command");
        Require(workspace_->Execute({ed::ReplaceUiFlow{document, std::move(flow)}}, revision));
        return;
    }
    if (source->Kind() != ed::DocumentKind::UiDocument)
        throw std::runtime_error("ui.document_kind");
    auto ui = std::get<u::Document>(source->data);
    if (action == "add") {
        if (args.size() != 6)
            throw std::runtime_error("ui.arguments");
        const auto kind = Numeric(args[2]);
        if (kind == 0 || kind > 14)
            throw std::runtime_error("ui.widget_kind");
        u::Widget w;
        w.id = UiId();
        w.parent = Numeric(args[3]);
        w.kind = static_cast<u::Kind>(kind);
        w.name = "Widget " + std::to_string(ui.widgets.size());
        w.text = w.kind == u::Kind::Button ? "Button" : w.kind == u::Kind::Text ? "Text" : "";
        if (w.kind == u::Kind::Dropdown)
            w.options = "First\nSecond\nThird";
        w.layout.x = Real(args[4]);
        w.layout.y = Real(args[5]);
        w.order = static_cast<std::int64_t>(ui.widgets.size());
        if (w.kind == u::Kind::Panel || w.kind == u::Kind::Scroll ||
            w.kind == u::Kind::Horizontal || w.kind == u::Kind::Vertical ||
            w.kind == u::Kind::Grid) {
            w.layout.w = 400;
            w.layout.h = 240;
        }
        ui.widgets.push_back(std::move(w));
    } else if (action == "properties") {
        const auto id = Numeric(args.at(2));
        auto widget = std::find_if(ui.widgets.begin(), ui.widgets.end(),
                                   [&](const auto &w) { return w.id == id; });
        if (widget == ui.widgets.end())
            throw std::runtime_error("ui.widget_missing");
        std::istringstream pairs(args.at(3));
        std::string key, value;
        std::size_t count = 0;
        while (pairs >> key) {
            if (++count > 32 || !(pairs >> std::quoted(value)))
                throw std::runtime_error("ui.property_arguments");
            UiProperty(*widget, {key, value});
        }
    } else if (action == "set") {
        const auto id = Numeric(args.at(2));
        auto widget = std::find_if(ui.widgets.begin(), ui.widgets.end(),
                                   [&](const auto &w) { return w.id == id; });
        if (widget == ui.widgets.end())
            throw std::runtime_error("ui.widget_missing");
        UiProperty(*widget, {args.at(3), args.at(4)});
    } else if (action == "profile") {
        const auto values = UiNumbers(args.at(2), 3);
        ui.width = values[0];
        ui.height = values[1];
        ui.safe_area = values[2];
    } else if (action == "gesture") {
        const auto ids = UiIds(args.at(2));
        const auto d = UiNumbers(args.at(3), 6);
        const auto selectedAncestor = [&](const auto &widget) {
            auto parent = widget.parent;
            for (std::size_t depth = 0; parent && depth < 64; ++depth) {
                if (std::find(ids.begin(), ids.end(), parent) != ids.end())
                    return true;
                const auto found =
                    std::find_if(ui.widgets.begin(), ui.widgets.end(),
                                 [&](const auto &item) { return item.id == parent; });
                if (found == ui.widgets.end())
                    break;
                parent = found->parent;
            }
            return false;
        };
        for (auto &w : ui.widgets)
            if (w.id != ui.root && std::find(ids.begin(), ids.end(), w.id) != ids.end() &&
                !selectedAncestor(w)) {
                w.layout.x += d[0];
                w.layout.y += d[1];
                w.layout.w =
                    w.layout.mode == 1 ? w.layout.w + d[2] : std::max(0., w.layout.w + d[2]);
                w.layout.h =
                    w.layout.mode == 1 ? w.layout.h + d[3] : std::max(0., w.layout.h + d[3]);
                w.layout.rotation += d[4];
                if (d[5] > 0) {
                    w.layout.x = std::round(w.layout.x / d[5]) * d[5];
                    w.layout.y = std::round(w.layout.y / d[5]) * d[5];
                }
            }
    } else if (action == "group" || action == "ungroup" || action == "align") {
        const auto list = UiIds(args.at(2));
        std::set<std::uint64_t> ids(list.begin(), list.end());
        if (ids.empty() || ids.contains(ui.root))
            throw std::runtime_error("ui.root_protected");
        u::Documents docs;
        for (const auto &d : workspace_->Project()->Snapshot()->definition.documents)
            if (const auto *value = std::get_if<u::Document>(&d.data))
                docs.emplace(d.id.Raw(), *value);
        const auto frame = u::LayoutDocument(docs, ui.id, {}, {}, true);
        Require(frame);
        const auto rectangle = [&](std::uint64_t id) {
            const auto at =
                std::find_if(frame.Value().nodes.begin(), frame.Value().nodes.end(),
                             [&](const auto &n) { return n.widget == id && n.instance == 0; });
            if (at == frame.Value().nodes.end())
                throw std::runtime_error("ui.widget_missing");
            return at->bounds;
        };
        if (action == "group") {
            std::uint64_t parent = 0;
            double left = 1000000, top = 1000000, right = -1000000, bottom = -1000000;
            for (const auto &w : ui.widgets)
                if (ids.contains(w.id)) {
                    if (parent && parent != w.parent)
                        throw std::runtime_error("ui.group_same_parent_required");
                    parent = w.parent;
                    const auto r = rectangle(w.id);
                    left = std::min(left, r.x);
                    top = std::min(top, r.y);
                    right = std::max(right, r.x + r.w);
                    bottom = std::max(bottom, r.y + r.h);
                }
            const auto p = rectangle(parent);
            u::Widget group;
            group.id = UiId();
            group.parent = parent;
            group.name = "Group";
            group.kind = u::Kind::Panel;
            group.layout.x = left - p.x;
            group.layout.y = top - p.y;
            group.layout.w = right - left;
            group.layout.h = bottom - top;
            group.layout.padding = 0;
            group.overrides |= 128u;
            group.style_override = true;
            group.appearance.background = 0;
            group.appearance.padding = 0;
            u::Node virtual_group;
            virtual_group.widget = group.id;
            virtual_group.bounds = {left, top, right - left, bottom - top};
            auto grouped_frame = frame.Value();
            grouped_frame.nodes.push_back(virtual_group);
            UiReparent(group, parent, grouped_frame);
            for (auto &w : ui.widgets)
                if (ids.contains(w.id)) {
                    const auto r = rectangle(w.id);
                    w.parent = group.id;
                    w.layout.mode = 0;
                    w.layout.ax = w.layout.ay = w.layout.bx = w.layout.by = w.layout.px =
                        w.layout.py = 0;
                    w.layout.x = r.x - left;
                    w.layout.y = r.y - top;
                    w.layout.w = r.w;
                    w.layout.h = r.h;
                    const auto n =
                        std::find_if(frame.Value().nodes.begin(), frame.Value().nodes.end(),
                                     [&](const auto &v) { return v.widget == w.id; });
                    if (n != frame.Value().nodes.end())
                        w.layout.rotation = n->rotation;
                }
            ui.widgets.push_back(std::move(group));
        } else if (action == "ungroup") {
            for (const auto id : ids) {
                const auto at = std::find_if(ui.widgets.begin(), ui.widgets.end(),
                                             [&](const auto &w) { return w.id == id; });
                if (at == ui.widgets.end())
                    throw std::runtime_error("ui.widget_missing");
                const auto parent = at->parent;
                for (auto &w : ui.widgets)
                    if (w.parent == id)
                        UiReparent(w, parent, frame.Value());
            }
            std::erase_if(ui.widgets, [&](const auto &w) { return ids.contains(w.id); });
        } else {
            const auto reference = rectangle(*ids.begin());
            for (auto &w : ui.widgets)
                if (ids.contains(w.id)) {
                    const auto r = rectangle(w.id);
                    if (args.at(3) == "left")
                        w.layout.x += reference.x - r.x;
                    else if (args.at(3) == "center")
                        w.layout.x += reference.x + reference.w / 2 - r.x - r.w / 2;
                    else if (args.at(3) == "top")
                        w.layout.y += reference.y - r.y;
                    else if (args.at(3) == "middle")
                        w.layout.y += reference.y + reference.h / 2 - r.y - r.h / 2;
                    else
                        throw std::runtime_error("ui.align_mode");
                }
        }
    } else if (action == "delete" || action == "copy" || action == "cut" || action == "duplicate") {
        const auto selected = UiIds(args.at(2));
        std::set<std::uint64_t> ids(selected.begin(), selected.end());
        if (ids.contains(ui.root))
            throw std::runtime_error("ui.root_protected");
        for (std::size_t depth = 0; depth < ui.widgets.size(); ++depth)
            for (const auto &w : ui.widgets)
                if (ids.contains(w.parent))
                    ids.insert(w.id);
        if (action != "delete") {
            ui_clipboard_project_ = workspace_->Project()->Snapshot()->definition.id.Raw();
            ui_clipboard_.clear();
            ui_clipboard_styles_ = ui.styles;
            for (const auto &w : ui.widgets)
                if (ids.contains(w.id))
                    ui_clipboard_.push_back(w);
            ui_cut_document_ = action == "cut" ? ui_document_ : 0;
            ui_cut_revision_ = revision;
            if (action != "duplicate")
                return;
        }
        if (action == "delete")
            std::erase_if(ui.widgets, [&](const auto &w) { return ids.contains(w.id); });
        else {
            std::map<std::uint64_t, std::uint64_t> remap;
            for (const auto &w : ui_clipboard_)
                remap[w.id] = UiId();
            for (auto w : ui_clipboard_) {
                w.id = remap.at(w.id);
                if (remap.contains(w.parent))
                    w.parent = remap.at(w.parent);
                else
                    w.layout.x += 16, w.layout.y += 16;
                ui.widgets.push_back(std::move(w));
            }
        }
    } else if (action == "paste") {
        if (ui_clipboard_.empty())
            throw std::runtime_error("ui.clipboard_empty");
        if (ui_clipboard_project_ != workspace_->Project()->Snapshot()->definition.id.Raw())
            throw std::runtime_error("ui.clipboard_foreign_project");
        if (ui_cut_document_ && ui_cut_revision_ != revision)
            throw std::runtime_error("ui.clipboard_stale");
        const auto parent = Numeric(args.at(2));
        if (ui_cut_document_ == ui.id) {
            std::set<std::uint64_t> cut;
            for (const auto &w : ui_clipboard_)
                cut.insert(w.id);
            if (cut.contains(parent))
                throw std::runtime_error("ui.parent_cycle");
            for (auto &w : ui.widgets)
                if (cut.contains(w.id) && !cut.contains(w.parent))
                    w.parent = parent;
            Require(
                workspace_->Execute({ed::ReplaceUiDocument{document, std::move(ui)}}, revision));
            ui_cut_document_ = 0;
            return;
        }
        std::map<std::uint64_t, std::uint64_t> ids;
        for (const auto &w : ui_clipboard_)
            ids[w.id] = UiId();
        std::map<std::uint64_t, std::uint64_t> style_ids;
        for (const auto &style : ui_clipboard_styles_) {
            const auto at = std::find_if(ui.styles.begin(), ui.styles.end(),
                                         [&](const auto &s) { return s.id == style.id; });
            style_ids[style.id] = at != ui.styles.end() && *at != style ? UiId() : style.id;
        }
        for (auto style : ui_clipboard_styles_) {
            style.id = style_ids.at(style.id);
            if (style_ids.contains(style.parent))
                style.parent = style_ids.at(style.parent);
            if (std::none_of(ui.styles.begin(), ui.styles.end(),
                             [&](const auto &s) { return s.id == style.id; }))
                ui.styles.push_back(std::move(style));
        }
        for (auto w : ui_clipboard_) {
            w.id = ids.at(w.id);
            w.parent = ids.contains(w.parent) ? ids.at(w.parent) : parent;
            if (style_ids.contains(w.style))
                w.style = style_ids.at(w.style);
            ui.widgets.push_back(std::move(w));
        }
        if (ui_cut_document_) {
            const auto original = Asset(ui_cut_document_);
            const auto *old = workspace_->Project()->Snapshot()->Find(original);
            if (!old)
                throw std::runtime_error("ui.clipboard_stale");
            auto changed = std::get<u::Document>(old->data);
            std::set<std::uint64_t> removed;
            for (const auto &w : ui_clipboard_)
                removed.insert(w.id);
            if (original == document) {
                std::erase_if(ui.widgets, [&](const auto &w) { return removed.contains(w.id); });
            } else {
                std::erase_if(changed.widgets,
                              [&](const auto &w) { return removed.contains(w.id); });
                Require(workspace_->Execute({ed::ReplaceUiDocument{original, std::move(changed)},
                                             ed::ReplaceUiDocument{document, std::move(ui)}},
                                            revision));
                ui_cut_document_ = 0;
                return;
            }
            ui_cut_document_ = 0;
        }
    } else if (action == "reparent") {
        const auto ids = UiIds(args.at(2));
        const auto parent = Numeric(args.at(3));
        u::Documents docs;
        for (const auto &d : workspace_->Project()->Snapshot()->definition.documents)
            if (const auto *value = std::get_if<u::Document>(&d.data))
                docs.emplace(d.id.Raw(), *value);
        auto frame = u::LayoutDocument(docs, ui.id);
        Require(frame);
        for (auto &w : ui.widgets)
            if (std::find(ids.begin(), ids.end(), w.id) != ids.end()) {
                if (w.id == ui.root)
                    throw std::runtime_error("ui.root_protected");
                UiReparent(w, parent, frame.Value());
            }
    } else if (action == "style-add") {
        u::Style style;
        style.id = UiId();
        style.name = args.at(2);
        ui.styles.push_back(std::move(style));
    } else if (action == "style-set") {
        const auto id = Numeric(args.at(2));
        const auto at = std::find_if(ui.styles.begin(), ui.styles.end(),
                                     [&](const auto &s) { return s.id == id; });
        if (at == ui.styles.end())
            throw std::runtime_error("ui.style_missing");
        u::Widget temporary;
        temporary.appearance = *at;
        UiProperty(temporary, {args.at(3), args.at(4)});
        *at = temporary.appearance;
        at->id = id;
        if (args.at(3) == "name")
            at->name = args.at(4);
        if (args.at(3) == "font")
            at->font = Numeric(args.at(4));
        if (args.at(3) == "padding")
            at->padding = Real(args.at(4));
        if (args.at(3) == "spacing")
            at->spacing = Real(args.at(4));
        if (args.at(3) == "image")
            at->image = Numeric(args.at(4));
    } else
        throw std::runtime_error("ui.command_unknown");
    Require(workspace_->Execute({ed::ReplaceUiDocument{document, std::move(ui)}}, revision));
}

void UiWire(Wire &out) const {
    namespace u = epidemic::game::composition::ui;
    out.Number<2>(1);
    out.Number<8>(ui_document_);
    const auto *project = workspace_->Project();
    const auto snapshot = project ? project->Snapshot() : nullptr;
    const auto *doc = snapshot ? snapshot->Find(Asset(ui_document_)) : nullptr;
    const unsigned kind = doc ? static_cast<unsigned>(doc->Kind()) : 255;
    out.Number<1>(kind);
    std::string model;
    u::Frame preview, live;
    std::vector<std::string> problems;
    u::Documents docs;
    u::Flows flows;
    if (snapshot)
        for (const auto &d : snapshot->definition.documents) {
            if (const auto *ui = std::get_if<u::Document>(&d.data))
                docs.emplace(d.id.Raw(), *ui);
            if (const auto *flow = std::get_if<u::Flow>(&d.data))
                flows.emplace(d.id.Raw(), *flow);
        }
    if (kind == 3) {
        auto encoded = u::Encode(std::get<u::Document>(doc->data));
        if (encoded)
            model = std::move(encoded.Value());
        auto laid = u::LayoutDocument(docs, ui_document_, {}, {}, ui_mock_);
        if (laid)
            preview = std::move(laid.Value());
        else
            problems.push_back(laid.GetError().code);
    }
    if (kind == 4) {
        auto encoded = u::Encode(std::get<u::Flow>(doc->data));
        if (encoded)
            model = std::move(encoded.Value());
    }
    if (auto *session = workspace_->Session(); session && session->IsPlaying()) {
        auto frame = session->UiFrame();
        if (frame)
            live = std::move(frame.Value());
        else
            problems.push_back(frame.GetError().code);
    }
    UiResources(preview);
    UiResources(live);
    for (const auto &node : live.nodes)
        if (!node.problem.empty())
            problems.push_back("Live UI " + std::to_string(node.document) + " / " +
                               std::to_string(node.widget) + ": " + node.problem);
    for (const auto &node : preview.nodes)
        if (!node.problem.empty())
            problems.push_back("UI " + std::to_string(node.document) + " / " +
                               std::to_string(node.widget) + ": " + node.problem);
    for (const auto &diagnostic : u::References(docs, flows))
        problems.push_back(std::string(diagnostic.warning ? "Warning " : "Error ") +
                           std::to_string(diagnostic.document) + " / " +
                           std::to_string(diagnostic.widget) + ": " + diagnostic.code);
    out.Text(model);
    auto p = u::EncodeFrame(preview), l = u::EncodeFrame(live);
    out.Text(p ? p.Value() : std::string{});
    out.Text(l ? l.Value() : std::string{});

    struct Choice {
        std::uint64_t placement, type, part, kind, node;
        std::string field, label;
    };

    std::vector<Choice> choices;
    if (snapshot) {
        const auto *entry = snapshot->Find(snapshot->definition.entry_scene);
        const auto *scene =
            entry
                ? std::get_if<epidemic::game::composition::SceneCompositionDefinition>(&entry->data)
                : nullptr;
        if (scene)
            for (const auto &placement : scene->placements) {
                auto prefab = ed::MaterializePrefab(snapshot->definition, placement.prefab);
                if (!prefab)
                    continue;
                const auto *prefab_doc = snapshot->Find(placement.prefab);
                const auto walk = [&](auto &self, const ed::comp::PrefabNode &node,
                                      std::string path) -> void {
                    for (const auto &c : node.components)
                        if (const auto *type = schema_.components.Find(c.type))
                            for (const auto &property : type->properties) {
                                if (choices.size() >= 1024)
                                    break;
                                choices.push_back(
                                    {placement.node.Raw(), c.type.Raw(), c.part.Raw(),
                                     static_cast<std::uint64_t>(property.kind), node.id.Raw(),
                                     property.name,
                                     path + " / " + type->name + " / " + property.name});
                            }
                    for (const auto &child : node.children)
                        self(self, child, path + " / Child");
                };
                walk(walk, prefab.Value().root,
                     prefab_doc ? prefab_doc->name : std::string{"Entity"});
            }
        for (const auto &d : snapshot->definition.documents)
            if (const auto *graph = std::get_if<rt::graph::GraphDefinition>(&d.data))
                for (const auto &node : graph->nodes)
                    for (const auto &port : node.ports)
                        if (port.kind == rt::graph::PortKind::Data &&
                            port.direction == rt::graph::PortDirection::Output &&
                            (port.type_id == rt::graph::kI64Type ||
                             port.type_id == rt::graph::kF64Type) &&
                            choices.size() < 1024)
                            choices.push_back({0, 0, port.id.Raw(),
                                               port.type_id == rt::graph::kI64Type ? 0ull : 1ull,
                                               node.id.Raw(),
                                               "@graph:" + std::to_string(d.id.Raw()),
                                               d.name + " / " + node.name + " / " + port.name +
                                                   " (published Graph output)"});
    }
    out.Number<4>(choices.size());
    for (const auto &c : choices) {
        out.Number<8>(c.placement);
        out.Number<8>(c.type);
        out.Number<8>(c.part);
        out.Number<8>(c.node);
        out.Number<1>(c.kind);
        out.Text(c.field);
        out.Text(c.label);
    }
    out.Number<4>(problems.size());
    for (const auto &problem : problems)
        out.Text(problem);
    out.Number<8>(snapshot ? snapshot->definition.entry_ui.Raw() : 0);
    out.Number<4>(flows.size());
    for (const auto &[id, flow] : flows) {
        (void)id;
        auto bytes = u::Encode(flow);
        out.Text(bytes ? bytes.Value() : std::string{});
    }
    std::vector<std::tuple<std::uint64_t, std::uint64_t, std::string>> templates;
    for (const auto &[id, ui] : docs)
        for (const auto &w : ui.widgets)
            if (w.kind != u::Kind::Canvas && w.kind != u::Kind::Reusable && templates.size() < 1024)
                templates.emplace_back(id, w.id, w.name);
    out.Number<4>(templates.size());
    for (const auto &[document, widget, name] : templates) {
        out.Number<8>(document);
        out.Number<8>(widget);
        out.Text(name);
    }
    const auto operations = epidemic::game::composition::arena::Operations();
    out.Number<4>(std::count_if(operations.begin(), operations.end(), [](const auto &op) {
        return op.kind == rt::graph::Operation::NativeCall;
    }));
    for (const auto &operation : operations)
        if (operation.kind == rt::graph::Operation::NativeCall) {
            out.Text(operation.id);
            out.Text(operation.name);
        }

    struct EventChoice {
        std::uint64_t placement, id;
        std::string label;
    };

    std::vector<EventChoice> events;
    if (snapshot) {
        const auto *entry = snapshot->Find(snapshot->definition.entry_scene);
        const auto *scene =
            entry
                ? std::get_if<epidemic::game::composition::SceneCompositionDefinition>(&entry->data)
                : nullptr;
        if (scene)
            for (const auto &placement : scene->placements) {
                auto prefab = ed::MaterializePrefab(snapshot->definition, placement.prefab);
                if (!prefab)
                    continue;
                const auto append = [&](const auto &behavior) {
                    for (const auto &event : behavior.events) {
                        if (events.size() >= 256)
                            break;
                        const auto *graph = snapshot->Find(rt::AssetId{behavior.graph});
                        if (std::none_of(events.begin(), events.end(), [&](const auto &value) {
                                return value.placement == placement.node.Raw() &&
                                       value.id == event.event.Raw();
                            }))
                            events.push_back({placement.node.Raw(), event.event.Raw(),
                                              (graph ? graph->name : std::string{"Graph"}) +
                                                  " / Registered event " +
                                                  std::to_string(events.size() + 1)});
                    }
                };
                for (const auto &behavior : prefab.Value().root.behaviors)
                    append(behavior);
                for (const auto &component : prefab.Value().root.components)
                    for (const auto &behavior : component.behaviors)
                        append(behavior);
            }
    }
    out.Number<4>(events.size());
    for (const auto &event : events) {
        out.Number<8>(event.placement);
        out.Number<8>(event.id);
        out.Text(event.label);
    }

    struct RegionChoice {
        std::uint64_t image, id;
        std::string name;
    };

    std::vector<RegionChoice> regions;
    if (const auto *folder = workspace_->Folder())
        for (const auto &sheet : folder->SpriteSheets())
            for (const auto &region : sheet.regions)
                if (!region.missing && regions.size() < 1024)
                    regions.push_back({sheet.texture.Raw(), region.id, region.name});
    out.Number<4>(regions.size());
    for (const auto &r : regions) {
        out.Number<8>(r.image);
        out.Number<8>(r.id);
        out.Text(r.name);
    }
    std::set<std::string> signals;
    for (const auto &[id, flow] : flows) {
        (void)id;
        for (const auto &t : flow.transitions)
            if (!t.event.starts_with("ButtonClick:") && t.event != "OnEnter" && t.event != "OnExit")
                signals.insert(t.event);
    }
    out.Number<4>(signals.size());
    for (const auto &signal : signals) {
        out.Text(signal);
        out.Number<8>(Id::FromString(signal).Raw());
    }
    std::uint64_t sample_font = 0;
    if (const auto *folder = workspace_->Folder())
        for (const auto &source : folder->Sources())
            if (source.relative_path == "Content/UI/Fonts/NotoSans.ttf" && !source.IsTrashed() &&
                !source.cooked_key.empty() &&
                source.type == rt::AssetType{Id::FromString("epidemic.font.sfnt")})
                sample_font = source.id.Raw();
    out.Number<8>(sample_font);
}
