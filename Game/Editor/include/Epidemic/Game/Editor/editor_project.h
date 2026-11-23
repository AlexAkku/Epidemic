#pragma once
#include "Epidemic/Game/Composition/game_ui.h"
#include "Epidemic/Game/Composition/graph_host.h"
#include "Epidemic/Game/Composition/scene_composition.h"
#include "Epidemic/Runtime/Assets/asset_services.h"
#include <filesystem>
#include <map>
#include <variant>
#include <set>

namespace epidemic::game::editor {
namespace comp = gameplay::composition;
struct EditRequest;
struct EditReceipt;
struct PlayOptions;
class PlaySession;
class ProjectFolder;
using DocumentData = std::variant<composition::SceneCompositionDefinition, comp::PrefabDefinition,
                                  runtime::graph::GraphDefinition, composition::ui::Document, composition::ui::Flow>;
enum class DocumentKind { Scene=0, Prefab=1, Graph=2, UiDocument=3, UiFlow=4 };

// Editor-only metadata. Runtime GraphDefinition remains the semantic authority.
struct GraphNodePosition {
    std::uint64_t node = 0;
    double x = 0, y = 0;
    bool operator==(const GraphNodePosition &) const = default;
};

struct GraphNodeSettings {
    std::uint64_t node = 0;
    std::int64_t preview_default = 0; // Input node values for editor-only VM preview.
    std::string comment, group;
    bool bookmark = false, breakpoint = false; // Debug activation belongs to F-II.4.
    std::uint8_t numeric_mode=0, numeric_seed=255; // Auto/i64/f64; legacy seeds resolve from persisted port types.
    bool operator==(const GraphNodeSettings &) const = default;
};

struct EditorDocument {
    runtime::AssetId id{};

    std::string name;
    std::uint64_t revision = 0;
    DocumentData data;
    std::vector<GraphNodePosition> graph_layout{};
    std::vector<GraphNodeSettings> graph_settings{};

    [[nodiscard]] DocumentKind Kind() const noexcept {
        return static_cast<DocumentKind>(data.index());
    }

};

struct ProjectSystem {
    foundation::StringId id{};
    runtime::AssetId scene{};
    runtime::AssetId graph{};
    bool enabled = true;
    bool operator==(const ProjectSystem &) const = default;
};

struct PrefabLink {
    comp::PrefabNodeId id{};
    runtime::AssetId owner{};
    comp::PrefabNodeId parent{};
    runtime::AssetId target{};
    bool operator==(const PrefabLink &) const = default;
};

struct UserOperation {
    std::string id, name, type, method, source;
    std::uint64_t line = 1;
    bool operator==(const UserOperation &) const = default;
};
struct UserSchema {
    std::string assembly, fingerprint;
    comp::DescribedComponent component;
    std::vector<UserOperation> operations;
    bool inherit_defaults = true; // Absent in legacy archives: convert copied defaults once.
    bool operator==(const UserSchema &) const = default;
};
struct ProjectDefinition {
    foundation::StringId id{};

    runtime::AssetId entry_scene{};

    std::vector<EditorDocument> documents;
    std::vector<ProjectSystem> systems{};
    std::vector<PrefabLink> prefab_links{};
    std::vector<UserSchema> user_schemas{};
    runtime::AssetId entry_ui{};
};

struct ProjectSchema {
    gameplay::entities::EntityService &entities;
    const comp::ComponentRegistry &components;
    std::vector<std::pair<runtime::graph::TypeId, runtime::graph::Operation>> operations;
    comp::ComponentRegistry *user_components = nullptr;
};

struct ReferenceTypeInfo { runtime::graph::TypeId type; std::string name; };
inline auto ReferenceTypes(const ProjectSchema &schema) {
    namespace g = runtime::graph;
    std::vector<ReferenceTypeInfo> types{{g::kEntityReferenceType,"Entity"},{g::kInstanceReferenceType,"Prefab Instance"},{g::kPrefabReferenceType,"Prefab Definition"}};
    for (const auto &component : schema.components.Types()) types.push_back({g::ComponentReferenceType(g::TypeId{component.id.Raw()}),component.name});
    return types;
}
struct ReferenceDescription { bool available = false; std::string label, reason; };
struct ReferenceCandidate { runtime::graph::GraphReference value; std::string label; };
[[nodiscard]] std::vector<ReferenceCandidate> GraphReferenceCandidates(const ProjectDefinition &, runtime::AssetId document, runtime::graph::ElementId element);
[[nodiscard]] ReferenceDescription DescribeGraphReference(const ProjectDefinition &, const runtime::graph::GraphReference &);
[[nodiscard]] foundation::Result<void> CheckGraphReferenceScope(const ProjectDefinition &, runtime::AssetId graph, const runtime::graph::GraphReference &);

inline auto EffectiveOperations(const ProjectDefinition &project, const ProjectSchema &schema) {
    auto operations = schema.operations;
    operations.emplace_back(runtime::graph::kReferenceNodeType,runtime::graph::Operation::Reference);
    for (const auto &reference : ReferenceTypes(schema)) operations.emplace_back(runtime::graph::ReferenceCheckType(reference.type),runtime::graph::Operation::ReferenceValid);
    for (const auto &type : project.user_schemas)
        for (const auto &op : type.operations)
            operations.emplace_back(runtime::graph::TypeId::FromString(op.id),runtime::graph::Operation::NativeCall);
    return operations;
}

[[nodiscard]] foundation::Result<void> InstallUserSchemas(const ProjectDefinition &project,const ProjectSchema &schema);

struct ProjectSnapshot {
    ProjectDefinition definition;
    std::shared_ptr<const runtime::IAssetCatalog> assets;
    std::uint64_t state_id = 0;
    [[nodiscard]] const EditorDocument *Find(runtime::AssetId id) const noexcept;
};

[[nodiscard]] foundation::Result<comp::GraphBehaviorDefinition>
DefaultGraphBehavior(const ProjectDefinition &definition, const ProjectSchema &schema,
                     runtime::AssetId graph, foundation::StringId id);
using LinkedPrefabSources = std::map<std::uint64_t, runtime::AssetId>;

[[nodiscard]] foundation::Result<comp::PrefabDefinition>
MaterializePrefab(const ProjectDefinition &definition, runtime::AssetId prefab,
                  LinkedPrefabSources *linked_sources = nullptr);

[[nodiscard]] foundation::Result<std::shared_ptr<const runtime::IAssetCatalog>>
ValidateProject(const ProjectDefinition &definition, const ProjectSchema &schema);

class EditorProject final {
  public:
    [[nodiscard]] static foundation::Result<std::unique_ptr<EditorProject>>
    Create(std::filesystem::path file, ProjectDefinition definition, const ProjectSchema &schema);
    [[nodiscard]] static foundation::Result<std::unique_ptr<EditorProject>>
    Open(const std::filesystem::path &file, const ProjectSchema &schema);
    [[nodiscard]] foundation::Result<void> Save();
    [[nodiscard]] foundation::Result<std::unique_ptr<PlaySession>> Play(PlayOptions options) const;
    EditorProject(const EditorProject &) = delete;
    EditorProject &operator=(const EditorProject &) = delete;

    [[nodiscard]] std::shared_ptr<const ProjectSnapshot> Snapshot() const noexcept {
        return current_;
    }

    [[nodiscard]] const std::filesystem::path &File() const noexcept {
        return file_;
    }

    [[nodiscard]] bool IsDirty() const noexcept {
        return current_->state_id != saved_state_;
    }

    [[nodiscard]] bool IsDirty(runtime::AssetId document) const;

    [[nodiscard]] std::uint64_t Revision() const noexcept {
        return epoch_;
    }

    [[nodiscard]] foundation::Result<EditReceipt> Execute(const EditRequest &request);
    [[nodiscard]] foundation::Result<void> Undo();
    [[nodiscard]] foundation::Result<void> Redo();

    [[nodiscard]] bool CanUndo() const noexcept {
        return !undo_.empty();
    }

    [[nodiscard]] bool CanRedo() const noexcept {
        return !redo_.empty();
    }

  private:
    friend class ProjectFolder; // Folder commits preserve retired IDs and save points.

    EditorProject(std::filesystem::path file, const ProjectSchema &schema)
        : file_(std::move(file)), schema_(schema) {
    }

    std::filesystem::path file_;
    ProjectSchema schema_;
    std::shared_ptr<const ProjectSnapshot> current_;
    std::shared_ptr<const ProjectSnapshot> saved_snapshot_;
    std::uint64_t epoch_ = 1, next_state_ = 2, next_document_ = 1, saved_state_ = 0;
    std::unordered_map<std::uint64_t, std::uint64_t> saved_documents_;
    std::vector<std::shared_ptr<const ProjectSnapshot>> undo_, redo_;
    // IDs are scoped by document, shared by all element kinds, and never reused
    // after deletion or after branching history. Undo restores snapshots verbatim.
    std::set<std::pair<std::uint64_t, std::uint64_t>> used_ids_;
    void RememberIds(const ProjectDefinition &definition);
};

} // namespace epidemic::game::editor
