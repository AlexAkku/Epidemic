#pragma once
#include "Epidemic/Game/Editor/editor_project.h"

namespace epidemic::game::editor::detail {
[[nodiscard]] foundation::Result<void> ValidateUiBindings(const ProjectDefinition &,
                                                          const ProjectSchema &);
}
