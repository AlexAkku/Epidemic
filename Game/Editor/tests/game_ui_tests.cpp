#include "../example/arena_sample.h"
#include "../example/ui_sample.h"
#include <algorithm>
#include <iostream>
#include <cstdio>
#include <limits>
namespace ex = epidemic::game::editor::example;
namespace ed = epidemic::game::editor;
namespace u = epidemic::game::composition::ui;
namespace rt = epidemic::runtime;
using ex::Take;

void Check(bool value, const char *why) {
    if (!value)
        throw std::runtime_error(why);
}

u::Widget Widget(u::Id id, u::Kind kind, std::array<double, 2> point) {
    u::Widget w;
    w.id = id;
    w.parent = 1;
    w.kind = kind;
    w.name = "Widget";
    w.text = "Привет";
    w.layout.x = point[0];
    w.layout.y = point[1];
    w.layout.w = 160;
    w.layout.h = 40;
    w.overrides = 128;
    return w;
}

void Model() {
    auto doc = u::Empty(100);
    doc.widgets.push_back(Widget(2, u::Kind::Button, {10, 20}));
    doc.widgets.push_back(Widget(3, u::Kind::Text, {200, 20}));
    auto bytes = Take(u::Encode(doc));
    Check(Take(u::DecodeDocument(bytes)) == doc, "Unicode document roundtrip");
    Check(!u::DecodeDocument(bytes + " unknown"), "unknown field accepted");
    auto invalid = doc;
    invalid.version = 2;
    Check(!u::Encode(invalid), "future version accepted");
    invalid = doc;
    invalid.widgets[1].parent = 2;
    Check(!u::Validate(invalid), "parent cycle");
    invalid = doc;
    invalid.widgets[1].layout.x = std::numeric_limits<double>::quiet_NaN();
    Check(!u::Validate(invalid), "NaN accepted");
    invalid = doc;
    invalid.widgets.push_back(invalid.widgets[1]);
    Check(!u::Validate(invalid), "duplicate identity");
    doc.widgets[1].layout.ax = doc.widgets[1].layout.bx = 1;
    doc.widgets[1].layout.px = 1;
    doc.widgets[1].layout.x = -10;
    u::Documents docs{{100, doc}};
    auto frame = Take(u::LayoutDocument(docs, 100));
    Check(frame.nodes[1].bounds.x == 1750, "anchor/pivot coordinate");
    Check(u::HitTest(frame, 1760, 25) == 2, "native hit");
    for (const auto width : {1280., 1920., 2560.}) {
        auto profiled = doc;
        profiled.width = width;
        profiled.height = width == 1280 ? 720 : 1080;
        const u::Documents profiles{{100, profiled}};
        const auto projected = Take(u::LayoutDocument(profiles, 100));
        Check(projected.nodes[1].bounds.x == width - 170 &&
                  u::HitTest(projected, width - 160, 25) == 2,
              "Resolution profile changed anchor/hit-test semantics");
        Check(Take(u::EncodeFrame(projected)) ==
                  Take(u::EncodeFrame(Take(u::LayoutDocument(profiles, 100)))),
              "Native layout projection is not deterministic");
    }
    Check(Take(u::DecodeFrame(Take(u::EncodeFrame(frame)))).nodes[1].text == "Привет",
          "frame DTO Unicode");
    auto stretched = doc;
    stretched.widgets[1].layout = {};
    stretched.widgets[1].layout.mode = 1;
    stretched.widgets[1].layout.w = -20;
    stretched.widgets[1].layout.h = -10;
    auto stretch_frame = Take(u::LayoutDocument({{100, stretched}}, 100));
    Check(stretch_frame.nodes[1].bounds.w == 1900 && stretch_frame.nodes[1].bounds.h == 1070,
          "Stretch mode/native signed size offsets");
    auto nested = u::Empty(101);
    nested.widgets.push_back(Widget(5, u::Kind::Panel, {0, 0}));
    nested.widgets.push_back(Widget(6, u::Kind::Button, {0, 0}));
    nested.widgets.back().parent = 5;
    auto clipped = nested;
    clipped.widgets[1].clip = true;
    clipped.widgets[2].layout.x = 120;
    const auto clip_frame = Take(u::LayoutDocument({{101, clipped}}, 101));
    Check(u::HitTest(clip_frame, 130, 10) == 6 && u::HitTest(clip_frame, 170, 10) == 0,
          "Child hit-test escaped its parent clip");
    docs.emplace(101, nested);
    doc.widgets[1].kind = u::Kind::Reusable;
    doc.widgets[1].template_document = 101;
    doc.widgets[1].template_widget = 5;
    docs[100] = doc;
    frame = Take(u::LayoutDocument(docs, 100));
    Check(frame.nodes.size() == 4 &&
              std::any_of(frame.nodes.begin(), frame.nodes.end(),
                          [](const auto &n) { return n.instance == 2 && n.source_widget == 6; }),
          "template children projection");
    docs[101].widgets[1].template_document = 100;
    docs[101].widgets[1].template_widget = 2;
    auto errors = u::References(docs, {});
    Check(std::any_of(errors.begin(), errors.end(),
                      [](const auto &e) { return e.code == "ui.template_cycle"; }),
          "template cycle missing");
    doc = u::Empty(100);
    auto group = Widget(2, u::Kind::Horizontal, {0, 0});
    group.layout.padding = 5;
    group.layout.spacing = 7;
    group.overrides = 128;
    doc.widgets.push_back(group);
    for (u::Id id = 3; id < 6; ++id) {
        auto child = Widget(id, u::Kind::Button, {0, 0});
        child.parent = 2;
        doc.widgets.push_back(child);
    }
    docs = {{100, doc}};
    frame = Take(u::LayoutDocument(docs, 100));
    Check(frame.nodes[2].bounds.x == 5 && frame.nodes[3].bounds.x == 172,
          "ordered horizontal layout");
    for (const auto kind : {u::Kind::Vertical, u::Kind::Grid}) {
        docs[100].widgets[1].kind = kind;
        frame = Take(u::LayoutDocument(docs, 100));
        Check(frame.nodes.size() == 5 && frame.nodes.back().bounds.h >= 0, "layout group");
    }
    docs[100].widgets[1].layout.mode = 2;
    docs[100].widgets[2].layout.ax = 1;
    docs[100].widgets[2].layout.bx = 1;
    Check(!u::LayoutDocument(docs, 100), "auto/stretch dependency cycle");
}

void Interaction() {
    auto d = u::Empty(20);
    d.widgets.push_back(Widget(2, u::Kind::Button, {10, 10}));
    d.widgets.push_back(Widget(3, u::Kind::Slider, {10, 70}));
    d.widgets.back().minimum = 0;
    d.widgets.back().maximum = 10;
    d.widgets.back().step = 2;
    d.widgets.push_back(Widget(4, u::Kind::Checkbox, {10, 130}));
    d.widgets.push_back(Widget(5, u::Kind::Input, {10, 190}));
    d.widgets.back().text = "";
    d.widgets.back().max_length = 8;
    d.widgets.back().options = "Введите имя";
    d.widgets.push_back(Widget(6, u::Kind::Dropdown, {10, 250}));
    d.widgets.back().options = "Один\nДва\nТри";
    u::Flow f;
    f.id = 30;
    f.entry = 31;
    f.screens = {{31, 20, "Screen", 0, 0, false}, {32, 20, "Overlay", 300, 0, true}};
    f.transitions = {{40, 31, 32, 0, "Custom", "", u::Action::Overlay, 0}};
    u::Documents docs{{20, d}};
    u::Flows flows{{30, f}};
    u::Session session;
    Take(session.Start(30, flows));
    Check(Take(session.Present(docs, flows, {})).nodes[4].text == "Введите имя",
          "Input placeholder missing");
    std::uint64_t sequence = 0;
    auto input = [&](u::Input::Type type, std::array<double, 2> point = {}, unsigned key = 0,
                     std::string text = "") {
        u::Input i;
        i.type = type;
        i.x = point[0];
        i.y = point[1];
        i.key = key;
        i.text = std::move(text);
        i.sequence = ++sequence;
        return Take(session.Dispatch(i, docs, flows, {}));
    };
    auto disabled_docs = docs;
    disabled_docs.at(20).widgets[1].enabled = false;
    u::Session disabled_session;
    Take(disabled_session.Start(30, flows));
    u::Input disabled_click;
    disabled_click.type = u::Input::Type::Down;
    disabled_click.sequence = 1;
    disabled_click.x = disabled_click.y = 20;
    Take(disabled_session.Dispatch(disabled_click, disabled_docs, flows, {}));
    disabled_click.type = u::Input::Type::Up;
    disabled_click.sequence = 2;
    Check(Take(disabled_session.Dispatch(disabled_click, disabled_docs, flows, {})).empty(),
          "Disabled Button emitted an action");
    input(u::Input::Type::Down, {20, 20});
    Check(input(u::Input::Type::Up, {20, 20}).size() == 1, "button click");
    input(u::Input::Type::Key, {0, 0}, 9);
    Check(Take(session.Present(docs, flows, {})).nodes[2].focused, "Tab focus");
    input(u::Input::Type::Key, {0, 0}, 0x10009);
    Check(Take(session.Present(docs, flows, {})).nodes[1].focused, "Shift Tab focus");
    input(u::Input::Type::Down, {20, 80});
    input(u::Input::Type::Move, {600, 80});
    input(u::Input::Type::Up, {600, 80});
    Check(Take(session.Present(docs, flows, {})).nodes[2].value == 10, "captured slider clamp");
    input(u::Input::Type::Down, {20, 140});
    input(u::Input::Type::Up, {20, 140});
    Check(Take(session.Present(docs, flows, {})).nodes[3].value == 1, "checkbox state");
    input(u::Input::Type::Down, {20, 200});
    input(u::Input::Type::Text, {0, 0}, 0, "Я");
    input(u::Input::Type::Key, {0, 0}, 8);
    input(u::Input::Type::Text, {0, 0}, 0, "Имя");
    input(u::Input::Type::Key, {0, 0}, 13);
    Check(Take(session.Present(docs, flows, {})).nodes[4].text == "Имя", "IME committed UTF8 text");
    input(u::Input::Type::Text, {0, 0}, 0, "X");
    input(u::Input::Type::Key, {0, 0}, 27);
    Check(Take(session.Present(docs, flows, {})).nodes[4].text == "Имя", "Input cancel");
    input(u::Input::Type::Down, {20, 260});
    input(u::Input::Type::Up, {20, 260});
    Check(Take(session.Present(docs, flows, {})).nodes.size() == 9, "dropdown popup real rows");
    input(u::Input::Type::Key, {0, 0}, 40);
    Check(Take(session.Present(docs, flows, {})).nodes[5].text == "Два", "dropdown keyboard");
    Take(session.Signal("Custom", docs, flows, {}));
    Check(session.Modal(flows), "custom signal overlay");
    input(u::Input::Type::Key, {0, 0}, 9);
    const auto overlay = Take(session.Present(docs, flows, {}));
    Check(std::count_if(overlay.nodes.begin(), overlay.nodes.end(),
                        [](const auto &n) { return n.focused; }) == 1,
          "Overlay duplicated native focus in its underlay");
    Take(session.Navigate(u::Action::Back, 0, flows));
    Check(!session.Modal(flows), "Back overlay");
    auto dangling = flows;
    dangling[30].transitions.push_back(
        {43, 31, 32, 999, "ButtonClick:999", "", u::Action::Overlay, 0});
    const auto diagnostics = u::References(docs, dangling);
    Check(std::any_of(diagnostics.begin(), diagnostics.end(),
                      [](const auto &d) {
                          return d.code == "ui.transition_widget_missing_or_scope";
                      }),
          "Deleted/foreign ButtonClick reference was not diagnosed");
    flows[30].transitions = {{41, 31, 32, 0, "OnEnter", "", u::Action::Screen, 0},
                             {42, 32, 31, 0, "OnEnter", "", u::Action::Screen, 0}};
    Take(session.Start(30, flows));
    Check(!session.Present(docs, flows, {}), "automatic cycle bounded");
}

void BoundInput() {
    auto document = u::Empty(50);
    auto field = Widget(2, u::Kind::Input, {0, 0});
    field.binding.field = "label";
    field.binding.two_way = true;
    document.widgets.push_back(field);
    u::Documents docs{{50, document}};
    u::Flow flow;
    flow.id = 60;
    flow.entry = 61;
    flow.screens = {{61, 50, "Input", 0, 0, false}};
    u::Flows flows{{60, flow}};
    u::Session session;
    Take(session.Start(60, flows));
    const u::Reader reader = [](const auto &) {
        u::Value value;
        value.text = "Ж";
        value.available = true;
        return value;
    };
    u::Input input;
    input.type = u::Input::Type::Key;
    input.key = 9;
    input.sequence = 1;
    Take(session.Dispatch(input, docs, flows, reader));
    input.type = u::Input::Type::Text;
    input.text = "!";
    input.sequence = 2;
    Take(session.Dispatch(input, docs, flows, reader));
    input.type = u::Input::Type::Key;
    input.key = 13;
    input.text.clear();
    input.sequence = 3;
    auto effects = Take(session.Dispatch(input, docs, flows, reader));
    Check(effects.size() == 1 && effects.front().value.text == "Ж!",
          "Tab focused Input overwrote native bound value");
}

void Purchase(const std::filesystem::path &path) {
    ex::Schema schema;
    auto project = Take(ed::EditorProject::Create(path.parent_path() / "ui-purchase.epidemic",
                                                  ex::Arena(schema), schema.View()));
    auto play = Take(project->Play(ex::Options(schema)));
    auto *context = play->Context();
    const auto self = play->Instance(rt::SceneNodeId{1})->Objects().front().handle;
    auto &game = *context->gameplay;
    Take(game.Execute("gameplay.transform.setx.v1", self, 1000));
    const auto initial = Take(game.Execute("gameplay.economy.get.v1", self, 0));
    Check(!game.Purchase(self, rt::AssetId::FromString("arena.turret"), 10000),
          "insufficient funds purchase accepted");
    Take(game.Execute("gameplay.economy.award.v1", self, 25));
    const auto count = context->entities.AllEntities().size();
    Take(game.Purchase(self, rt::AssetId::FromString("arena.turret"), 25));
    Check(context->entities.AllEntities().size() == count + 1,
          "purchase did not spawn native entity");
    Check(Take(game.Execute("gameplay.economy.get.v1", self, 0)) == initial,
          "purchase currency mismatch");
    const auto cooldown = game.Purchase(self, rt::AssetId::FromString("arena.turret"), 25);
    Check(!cooldown && cooldown.GetError().code == "gameplay.purchase_cooldown",
          "purchase duplicate did not report cooldown");
    Take(game.Execute("gameplay.economy.award.v1", self, 25));
    for (int tick = 0; tick < 31; ++tick)
        Take(play->Tick({1}));
    const auto occupied_count = context->entities.AllEntities().size();
    const auto occupied_currency = Take(game.Execute("gameplay.economy.get.v1", self, 0));
    const auto occupied = game.Purchase(self, rt::AssetId::FromString("arena.turret"), 25);
    Check(!occupied && occupied.GetError().code == "gameplay.purchase_space_occupied",
          "occupied purchase did not reject after cooldown expired");
    Check(context->entities.AllEntities().size() == occupied_count &&
              Take(game.Execute("gameplay.economy.get.v1", self, 0)) == occupied_currency,
          "occupied purchase spawned an entity or charged currency");
    Take(play->Stop());
}

void Persistence(const std::filesystem::path &path, bool read) {
    ex::Schema schema;
    if (read) {
        auto project = Take(ed::EditorProject::Open(path, schema.View()));
        Check(project->Snapshot()->definition.entry_ui.IsValid(), "entry flow lost");
        Check(project->Snapshot()->definition.documents.size() == 12, "UI documents lost");
        auto play = Take(project->Play(ex::Options(schema)));
        auto frame = Take(play->UiFrame());
        Check(std::any_of(frame.nodes.begin(), frame.nodes.end(),
                          [](const auto &n) {
                              return n.text.find("Главное") != std::string::npos;
                          }),
              "separate process UI text lost");
        Take(play->Stop());
        return;
    }
    auto project = Take(ed::EditorProject::Create(path, ex::Arena(schema), schema.View()));
    std::uint64_t id = 10000;
    auto generated = ex::UiStarter(*project->Snapshot(), [&] { return ++id; });
    Take(project->Execute({project->Revision(), generated.first}));
    Check(project->Snapshot()->definition.entry_ui == generated.second, "UI entry history");
    Take(project->Undo());
    Check(project->Snapshot()->definition.documents.size() == 6, "UI Undo not atomic");
    Take(project->Redo());
    const auto hud = std::find_if(project->Snapshot()->definition.documents.begin(),
                                  project->Snapshot()->definition.documents.end(),
                                  [](const auto &d) { return d.name == "UI/HUD"; });
    auto hud_model = std::get<u::Document>(hud->data);
    auto event_button = Widget(20001, u::Kind::Button, {1100, 900});
    event_button.text = "Send Arena Graph";
    event_button.target = {u::Action::Event, 0, 1, 0, "Start.event", 0};
    hud_model.widgets.push_back(event_button);
    Take(project->Execute(
        {project->Revision(), {ed::ReplaceUiDocument{hud->id, std::move(hud_model)}}}));
    Take(project->Save());
    auto play = Take(project->Play(ex::Options(schema)));
    Check(play->UiModal(), "Main Menu modal native pause");
    auto frame = Take(play->UiFrame());
    const auto start = std::find_if(frame.nodes.begin(), frame.nodes.end(),
                                    [](const auto &n) { return n.text == "Начать"; });
    Check(start != frame.nodes.end(), "Start button missing");
    u::Input down;
    down.type = u::Input::Type::Down;
    down.sequence = 1;
    down.x = start->bounds.x + 20;
    down.y = start->bounds.y + 20;
    Take(play->UiInput(down));
    down.type = u::Input::Type::Up;
    down.sequence = 2;
    Take(play->UiInput(down));
    Check(!play->UiModal(), "Start did not leave menu");
    frame = Take(play->UiFrame());
    const auto earn = std::find_if(frame.nodes.begin(), frame.nodes.end(),
                                   [](const auto &n) { return n.text == "Получить 25"; });
    Check(earn != frame.nodes.end(), "HUD not native");
    const auto before_event = play->Activations().size();
    down.type = u::Input::Type::Down;
    down.sequence = 3;
    down.x = 1110;
    down.y = 910;
    Take(play->UiInput(down));
    down.type = u::Input::Type::Up;
    down.sequence = 4;
    Take(play->UiInput(down));
    Take(play->Tick({1}));
    Check(play->Activations().size() > before_event,
          "UI event did not reach native Graph at tick boundary");
    const auto state = play->RuntimeSnapshot();
    down.type = u::Input::Type::Down;
    down.sequence = 5;
    down.x = earn->bounds.x + 20;
    down.y = earn->bounds.y + 20;
    Take(play->UiInput(down));
    down.type = u::Input::Type::Up;
    down.sequence = 6;
    Take(play->UiInput(down));
    Check(play->RuntimeSnapshot().tick == state.tick, "UI advanced game clock");
    Take(play->Tick({1}));
    Check(Take(play->UiFrame()).tick == state.tick + 1, "publication tick not committed");
    Take(play->Pause());
    auto paused = Take(play->UiFrame());
    Take(play->Pump(std::chrono::milliseconds{250}));
    Check(Take(play->UiFrame()).tick == paused.tick, "paused UI has own clock");
    Check(!play->Tick({1}), "direct Tick bypassed pause");
    Take(play->StepTick());
    Check(Take(play->UiFrame()).tick == paused.tick + 1,
          "UI publication missing native single Step");
    Take(play->Stop());
    Check(!project->IsDirty(), "Play modified authoring");
}

// Exercise the real native Graph-to-Flow route, not a direct Session::Signal.
void GraphSignalRoundtrip(const std::filesystem::path &path) {
    ex::Schema schema;
    auto definition = ex::Arena(schema);
    auto &graph = std::get<rt::graph::GraphDefinition>(definition.documents.back().data);
    auto start = graph.nodes.front();
    auto signal = *std::find_if(graph.nodes.begin(), graph.nodes.end(),
                                [](const auto &n) { return n.name == "Spawn"; });
    signal.type_id = ex::Id("gameplay.ui.signal.v1");
    for (auto &port : signal.ports)
        if (port.name == "argument")
            port.default_value = std::bit_cast<std::int64_t>(ex::Id("qa.graph.signal").Raw());
    graph.nodes = {start, signal};
    graph.connections = {{ex::Id("qa.signal.edge"), ex::Id("Start.next"), ex::Id("Spawn.in")}};
    auto project = Take(ed::EditorProject::Create(path.parent_path() / "ui-graph-signal.epidemic",
                                                  std::move(definition), schema.View()));
    std::uint64_t identity = 30000;
    auto generated = ex::UiStarter(*project->Snapshot(), [&] { return ++identity; });
    Take(project->Execute({project->Revision(), generated.first}));
    const auto flow_document = std::find_if(project->Snapshot()->definition.documents.begin(),
                                             project->Snapshot()->definition.documents.end(),
                                             [](const auto &d) { return d.name == "UI/GameFlow"; });
    auto flow = std::get<u::Flow>(flow_document->data);
    const auto hud = std::find_if(flow.screens.begin(), flow.screens.end(),
                                   [](const auto &screen) { return screen.name == "HUD"; });
    const auto pause = std::find_if(flow.screens.begin(), flow.screens.end(),
                                     [](const auto &screen) { return screen.name == "Pause"; });
    flow.transitions.push_back({++identity, hud->id, pause->id, 0, "qa.graph.signal", "",
                                u::Action::Overlay, 0});
    Take(project->Execute({project->Revision(),
                           {ed::ReplaceUiFlow{flow_document->id, std::move(flow)}}}));
    Take(project->Save());
    auto play = Take(project->Play(ex::Options(schema)));
    auto frame = Take(play->UiFrame());
    const auto button = std::find_if(frame.nodes.begin(), frame.nodes.end(),
                                      [](const auto &n) { return n.text == "Начать"; });
    Check(button != frame.nodes.end(), "Signal test main menu missing");
    u::Input input;
    input.x = button->bounds.x + 10;
    input.y = button->bounds.y + 10;
    input.type = u::Input::Type::Down;
    input.sequence = 1;
    Take(play->UiInput(input));
    input.type = u::Input::Type::Up;
    input.sequence = 2;
    Take(play->UiInput(input));
    Check(!play->UiModal(), "Signal test did not leave menu");
    Check(Take(play->Send(rt::SceneNodeId{1}, {ex::Id("Start.event"), 0})) > 0,
          "Signal test did not activate the attached Prefab Graph");
    for (int tick = 0; tick < 60 && !play->UiModal(); ++tick)
        Take(play->Tick({1}));
    frame = Take(play->UiFrame());
    Check(play->UiModal() && std::any_of(frame.nodes.begin(), frame.nodes.end(),
                                         [](const auto &n) { return n.text == "Продолжить"; }),
          "Native Send UI Signal Graph operation did not open Pause overlay");
    Take(play->Stop());
    Check(!project->IsDirty(), "Graph UI Signal changed authoring");
}

int main(int argc, char **argv) {
    try {
        Check(argc == 3, "write|read path");
        const auto path = std::filesystem::path(argv[2]);
        if (std::string_view(argv[1]) == "write") {
            Model();
            Interaction();
            BoundInput();
            Purchase(path);
            GraphSignalRoundtrip(path);
            Persistence(path, false);
        } else
            Persistence(path, true);
        std::cout << "PASS native UI schema/layout/input/flow/publication/history/persistence\n";
        return 0;
    } catch (const std::exception &e) {
        std::fprintf(stderr, "%s\n", e.what());
        return 1;
    } catch (...) {
        std::fputs("Unexpected native UI exception\n", stderr);
        return 1;
    }
}
