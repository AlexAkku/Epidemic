#pragma once
#include "Epidemic/Game/Editor/editor_commands.h"
#include <functional>

namespace epidemic::game::editor::example {
// Ordinary authoring templates. All displayed live values come from Runtime bindings.
inline std::pair<std::vector<Command>, runtime::AssetId>
UiStarter(const ProjectSnapshot &project, const std::function<std::uint64_t()> &next,
          std::uint64_t sprite = 0) {
    namespace u = composition::ui;
    const auto *entry = project.Find(project.definition.entry_scene);
    const auto *scene =
        entry ? std::get_if<composition::SceneCompositionDefinition>(&entry->data) : nullptr;
    if (!scene)
        throw std::runtime_error("ui.starter_scene_required");
    for (const auto &d : project.definition.documents)
        if (d.name == "UI/MainMenu")
            throw std::runtime_error("ui.starter_already_exists");
    std::uint64_t actor = 0;
    for (const auto &placement : scene->placements) {
        const auto prefab = MaterializePrefab(project.definition, placement.prefab);
        if (prefab)
            for (const auto &c : prefab.Value().root.components)
                if (c.type == gameplay::TypeId::FromString("gameplay.state")) {
                    actor = placement.node.Raw();
                    break;
                }
        if (actor)
            break;
    }
    if (!actor)
        throw std::runtime_error("ui.starter_requires_gameplay_state_entity");
    const auto health = gameplay::TypeId::FromString("editor.example.health").Raw(),
               state = gameplay::TypeId::FromString("gameplay.state").Raw();
    const auto health_id = next(), menu_id = next(), hud_id = next(), pause_id = next(),
               over_id = next(), flow_id = next();
    u::Document healthbar = u::Empty(health_id), menu = u::Empty(menu_id), hud = u::Empty(hud_id),
                pause = u::Empty(pause_id), over = u::Empty(over_id);
    const auto add = [&](u::Document &doc, u::Kind kind, std::string name, std::string text,
                         u::Rect bounds) -> u::Widget & {
        u::Widget w;
        w.id = next();
        w.parent = doc.root;
        w.kind = kind;
        w.name = std::move(name);
        w.text = std::move(text);
        w.layout.x = bounds.x;
        w.layout.y = bounds.y;
        w.layout.w = bounds.w;
        w.layout.h = bounds.h;
        w.order = static_cast<std::int64_t>(doc.widgets.size());
        w.style_override = true;
        w.appearance.font_size = 24;
        w.appearance.background = 0xff292632;
        w.appearance.foreground = 0xffeeeeef;
        doc.widgets.push_back(std::move(w));
        return doc.widgets.back();
    };
    auto &health_progress = add(healthbar, u::Kind::Progress, "HealthBar", "", {0, 0, 360, 48});
    health_progress.binding = {actor, health, 0, "points", false};
    health_progress.maximum_binding = {actor, health, 0, "maximum", false};
    health_progress.appearance.foreground = 0xff85c88a;
    const auto progress_id = health_progress.id;
    const auto title = [&](u::Document &d, std::string text) {
        auto &w = add(d, u::Kind::Text, "Title", std::move(text), {600, 220, 720, 96});
        w.appearance.font_size = 48;
        w.text_align = 1;
    };
    title(menu, "Epidemic — Главное меню");
    title(pause, "Пауза");
    title(over, "Игра окончена");
    u::Flow flow = u::EmptyFlow(flow_id);
    const auto menu_screen = next(), hud_screen = next(), pause_screen = next(),
               over_screen = next();
    flow.entry = menu_screen;
    flow.screens = {{menu_screen, menu_id, "Main Menu", 80, 100, true},
                    {hud_screen, hud_id, "HUD", 400, 100, false},
                    {pause_screen, pause_id, "Pause", 720, 100, true},
                    {over_screen, over_id, "Game Over", 1040, 100, true}};
    auto &start = add(menu, u::Kind::Button, "Start", "Начать", {760, 380, 400, 64});
    start.target = {u::Action::Screen, hud_screen, 0, 0, "", 0};
    auto &name = add(menu, u::Kind::Input, "Player Name", "Игрок", {760, 480, 400, 56});
    name.max_length = 64;
    auto &options = add(menu, u::Kind::Dropdown, "Difficulty", "", {760, 560, 400, 56});
    options.options = "Обычная\nСложная\nТренировка";
    auto &sound = add(menu, u::Kind::Checkbox, "Sound Enabled", "Звук", {760, 640, 400, 48});
    sound.value = 1;
    auto &bar = add(hud, u::Kind::Reusable, "Player Health", "", {24, 24, 360, 48});
    bar.style_override = false;
    bar.template_document = health_id;
    bar.template_widget = progress_id;
    bar.binding = {actor, health, 0, "points", false};
    bar.maximum_binding = {actor, health, 0, "maximum", false};
    auto &health_text = add(hud, u::Kind::Text, "Health Value", "", {24, 80, 360, 44});
    health_text.binding = {actor, health, 0, "points", false};
    auto &money = add(hud, u::Kind::Text, "Money", "", {420, 24, 220, 48});
    money.binding = {actor, state, 0, "currency", false};
    auto &wave = add(hud, u::Kind::Text, "Wave", "", {680, 24, 220, 48});
    wave.binding = {actor, state, 0, "wave", false};
    auto &buy = add(hud, u::Kind::Button, "Buy Turret", "Купить турель · 25", {24, 900, 340, 64});
    buy.target = {u::Action::Purchase, 0, actor, 0, "", 25};
    for (const auto &placement : scene->placements)
        if (placement.node.Raw() == actor)
            buy.target.asset = placement.prefab.Raw();
    auto &award = add(hud, u::Kind::Button, "Earn Money", "Получить 25", {400, 900, 280, 64});
    award.target = {u::Action::Operation, 0, actor, 0, "gameplay.economy.award.v1", 25};
    auto &damage = add(hud, u::Kind::Button, "Damage", "Получить урон · 7", {720, 900, 340, 64});
    damage.target = {u::Action::Operation, 0, actor, 0, "gameplay.health.damage.v1", 7};
    auto &pause_button = add(hud, u::Kind::Button, "Pause", "Пауза", {1500, 24, 300, 56});
    pause_button.target = {u::Action::Overlay, pause_screen, 0, 0, "", 0};
    if (sprite) {
        auto &image = add(hud, u::Kind::Image, "Sprite", "", {1040, 24, 96, 96});
        image.image = sprite;
        image.appearance.foreground = 0xffffffff;
    }
    auto &maximum = add(pause, u::Kind::Reusable, "Maximum Health", "", {760, 330, 400, 48});
    maximum.style_override = false;
    maximum.template_document = health_id;
    maximum.template_widget = progress_id;
    maximum.binding = {actor, health, 0, "maximum", false};
    maximum.maximum_binding = {actor, health, 0, "maximum", false};
    auto &resume = add(pause, u::Kind::Button, "Resume", "Продолжить", {760, 430, 400, 64});
    resume.target.action = u::Action::Back;
    auto &back = add(pause, u::Kind::Button, "Back To Menu", "В главное меню", {760, 530, 400, 64});
    back.target = {u::Action::Screen, menu_screen, 0, 0, "", 0};
    auto &restart = add(over, u::Kind::Button, "Restart", "Начать заново", {760, 430, 400, 64});
    restart.target.action = u::Action::Restart;
    auto &over_menu = add(over, u::Kind::Button, "Menu", "В главное меню", {760, 530, 400, 64});
    over_menu.target = {u::Action::Screen, menu_screen, 0, 0, "", 0};
    flow.transitions.push_back(
        {next(), hud_screen, over_screen, 0, "PlayerDied", "", u::Action::Screen, actor});
    flow.transitions.push_back(
        {next(), hud_screen, pause_screen, 0, "GamePaused", "", u::Action::Overlay, 0});
    flow.transitions.push_back(
        {next(), pause_screen, hud_screen, 0, "GameResumed", "", u::Action::Back, 0});
    std::vector<Command> commands;
    commands.push_back(CreateDocument{{runtime::AssetId{foundation::StringId{health_id}},
                                       "UI/HealthBar", 0, std::move(healthbar)}});
    commands.push_back(CreateDocument{
        {runtime::AssetId{foundation::StringId{menu_id}}, "UI/MainMenu", 0, std::move(menu)}});
    commands.push_back(CreateDocument{
        {runtime::AssetId{foundation::StringId{hud_id}}, "UI/HUD", 0, std::move(hud)}});
    commands.push_back(CreateDocument{
        {runtime::AssetId{foundation::StringId{pause_id}}, "UI/Pause", 0, std::move(pause)}});
    commands.push_back(CreateDocument{
        {runtime::AssetId{foundation::StringId{over_id}}, "UI/GameOver", 0, std::move(over)}});
    const auto flow_asset = runtime::AssetId{foundation::StringId{flow_id}};
    commands.push_back(CreateDocument{{flow_asset, "UI/GameFlow", 0, std::move(flow)}});
    commands.push_back(SetEntryUiFlow{flow_asset});
    return {std::move(commands), flow_asset};
}
} // namespace epidemic::game::editor::example
