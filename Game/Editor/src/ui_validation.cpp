#include "ui_validation.h"
#include <algorithm>
#include <charconv>

namespace epidemic::game::editor::detail {
namespace {
namespace u = composition::ui;

const comp::PrefabNode *Node(const comp::PrefabNode &root, std::uint64_t id) {
    if (!id || root.id.Raw() == id)
        return &root;
    for (const auto &child : root.children)
        if (const auto *n = Node(child, id))
            return n;
    return nullptr;
}

std::optional<comp::PropertyKind> Kind(const ProjectDefinition &project,
                                       const ProjectSchema &schema, const u::Binding &binding) {
    if (binding.field.starts_with("@graph:")) {
        std::uint64_t id = 0;
        const auto text = std::string_view(binding.field).substr(7);
        const auto parse = std::from_chars(text.data(), text.data() + text.size(), id);
        if (parse.ec != std::errc{} || parse.ptr != text.data() + text.size() || binding.component)
            return {};
        for (const auto &doc : project.documents)
            if (doc.id.Raw() == id)
                if (const auto *graph = std::get_if<runtime::graph::GraphDefinition>(&doc.data))
                    for (const auto &node : graph->nodes)
                        if (node.id.Raw() == binding.node)
                            for (const auto &port : node.ports)
                                if (port.id.Raw() == binding.part &&
                                    port.kind == runtime::graph::PortKind::Data &&
                                    port.direction == runtime::graph::PortDirection::Output) {
                                    if (port.type_id == runtime::graph::kI64Type)
                                        return comp::PropertyKind::Integer;
                                    if (port.type_id == runtime::graph::kF64Type)
                                        return comp::PropertyKind::Real;
                                }
        return {};
    }
    const auto scene = std::find_if(project.documents.begin(), project.documents.end(),
                                    [&](const auto &d) { return d.id == project.entry_scene; });
    if (scene == project.documents.end())
        return {};
    const auto *definition = std::get_if<composition::SceneCompositionDefinition>(&scene->data);
    if (!definition)
        return {};
    const auto placement =
        std::find_if(definition->placements.begin(), definition->placements.end(),
                     [&](const auto &p) { return p.node.Raw() == binding.placement; });
    if (placement == definition->placements.end())
        return {};
    const auto prefab = MaterializePrefab(project, placement->prefab);
    if (!prefab)
        return {};
    const auto *node = Node(prefab.Value().root, binding.node);
    if (!node)
        return {};
    const auto component =
        std::find_if(node->components.begin(), node->components.end(), [&](const auto &c) {
            return c.type.Raw() == binding.component && c.part.Raw() == binding.part;
        });
    if (component == node->components.end())
        return {};
    const auto *info = schema.components.Find(component->type);
    if (!info)
        return {};
    const auto property = std::find_if(info->properties.begin(), info->properties.end(),
                                       [&](const auto &p) { return p.name == binding.field; });
    if (property == info->properties.end())
        return {};
    return property->kind;
}

u::Kind WidgetKind(const ProjectDefinition &p, const u::Widget &w, std::size_t depth = 0) {
    if (w.kind != u::Kind::Reusable || !w.template_document || depth >= 64)
        return w.kind;
    for (const auto &doc : p.documents)
        if (doc.id.Raw() == w.template_document)
            if (const auto *ui = std::get_if<u::Document>(&doc.data))
                for (const auto &widget : ui->widgets)
                    if (widget.id == w.template_widget)
                        return WidgetKind(p, widget, depth + 1);
    return w.kind;
}
} // namespace

foundation::Result<void> ValidateUiBindings(const ProjectDefinition &project,
                                            const ProjectSchema &schema) {
    const auto fail = []() {
        return foundation::Result<void>::Failure(
            foundation::Error::Create("ui.binding_type", "UI binding field type rejected"));
    };
    for (const auto &doc : project.documents)
        if (const auto *ui = std::get_if<u::Document>(&doc.data))
            for (const auto &w : ui->widgets) {
                const auto kind = WidgetKind(project, w);
                const auto primary = Kind(project, schema, w.binding),
                           maximum = Kind(project, schema, w.maximum_binding);
                if (maximum && *maximum != comp::PropertyKind::Integer &&
                    *maximum != comp::PropertyKind::Real)
                    return fail();
                if (w.binding.two_way && w.binding.field.starts_with("@graph:"))
                    return fail();
                if (!primary)
                    continue; // Missing references remain authorable with explicit Problems.
                const bool numeric =
                    *primary == comp::PropertyKind::Integer || *primary == comp::PropertyKind::Real;
                if (w.binding.two_way &&
                    ((kind == u::Kind::Slider && !numeric) ||
                     (kind == u::Kind::Checkbox && *primary != comp::PropertyKind::Boolean) ||
                     (kind == u::Kind::Input && *primary != comp::PropertyKind::String)))
                    return fail();
                if ((w.binding_target == 3 || w.binding_target == 4) && !numeric &&
                    *primary != comp::PropertyKind::Boolean)
                    return fail();
                if ((w.binding_target == 0 || w.binding_target == 2) &&
                    (kind == u::Kind::Progress || kind == u::Kind::Slider) && !numeric)
                    return fail();
            }
    return foundation::Result<void>::Success();
}
} // namespace epidemic::game::editor::detail
