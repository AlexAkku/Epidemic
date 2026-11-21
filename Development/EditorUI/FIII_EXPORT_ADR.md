# F-III EXPORT ADR — независимая Windows игра

21 ноября 2026. Решение для F-III.3; game exporter ещё отсутствует. [Baseline](FIII_BASELINE.md).

## Выбор поставки

Основной путь: **prebuilt native x64 game runner** с Debug/Release templates + compiled project package. Пользовательский C++ engine/plugin code требует project-specific executable и C++ toolchain на build host; это отдельный явно выбранный профиль, не обязательная перекомпиляция engine при каждом Build. Никакого IntelliJ/JCEF/JBR/Node в game target. `Build-Standalone.ps1` продолжает поставлять Editor и не становится game exporter.

Будущий target/entry `EpidemicGameRunner` (пока отсутствует) связывает EngineBase/Runtime/GameFramework/Composition, shared project readers и Runtime Presentation. Extract reusable compiled-resource readers/compiler adapters из Editor Core по dependency review; не тащить EditorWorkspace/Bridge/Inspector/Java и editor schema examples в release player. Schema рецепты нужных gameplay components регистрирует тот же shared native composition module, не test-only host schema. Public Engine API не расширять без отдельной проверки совместимости.

Запуск будущего продукта: `Game.exe --project GameData/game.manifest --user-data <writable-directory>`; default manifest разрешается относительно EXE. Runner создаёт native Host, проверяет manifest/closure, собирает Runtime services, entry Scene/Flow, input/router, renderer/audio; монотонное elapsed отдаёт одному C++ fixed-clock accumulator (60 Hz, bounded catch-up как Play). Presentation poll не является вторым simulation tick. Параметры — выбранный контракт CLI, **сегодня такой команды нет**.

## Доказанный native путь и missing links

Существующий target `EpidemicCompositionExample`, `Game/Composition/example/vertical_slice.cpp`, собирается и исполняется без JVM, но использует HeadlessBackend. Это доказательство native Graph/Scene/Entity composition link, не готовая оконная игра и не project loader. Windows Host/Renderer/XAudio2 библиотеки уже есть отдельно.

| Missing link | Где переиспользовать / задача F-III.3 |
|---|---|
| Package-consuming native entry + trusted gameplay registration | Composition + Runtime services; новый player target, shared schema registration, no demo-only dependencies |
| Runtime-readable authoring compilation/cook | Project archive/source metadata + Graph compiler; выделить immutable readers и compiler output, не runtime authoring writer |
| Window/input/Game render projection adapter | Presentation Host/Renderer + существующие ScenePreview semantics; убрать зависимость от JAWT и Java DTO |
| UI/animation/audio/font/material consumers | F-III.1/2 native compiled contracts; без этих readers Export не PASS |
| Build job/settings/templates/dependency manifest | Editor command/job owner, roots/closure validation, private IPC events и reconnect |
| Managed target deployment | Existing managed bridge/worker; явная target runtime policy, без SDK на компьютере игрока |
| Atomic package/launch/security/licenses | Staged output + full verification + publication, readonly package roots, writable user data, notices |

## Package и dependency contract v1

Manifest schema `epidemic.game-package` v1: engine/ABI/template/recipe versions, target x64/config, project identity, entry Scene/Flow, ordered resource entries (stable ID/type/version/content SHA256/path/size), typed dependency edges, optional managed assemblies/runtime requirements, licenses/attributions. Только относительные canonical package paths; запрещены traversal, device paths, symlink escape, duplicate/case-colliding paths, undeclared dependencies и arbitrary executable commands.

Dependency closure строится тем же typed index, что и Problems/Inspector: scene→prefab→layers→texture/regions/material, graph→operations/managed, UI→flow/fonts/audio/targets, animations/tilemaps→regions. Missing/retired/uncooked refs блокируют сборку с source identity. Не копировать всё Content вслепую и не пропускать неизвестные asset types. Debug symbols/source maps добавляются только в Debug profile.

Deterministic cook сортирует stable IDs/paths, фиксирует recipe/importer/toolchain/target versions, не включает machine paths/timestamps/session handles. Измерять reproducibility payload/manifest на двух clean outputs; timestamp/signing EXE отдельно. Immutable existing Resources и hash-keys используются повторно; изменение recipe меняет key. Package runtime никогда не скачивает code/assets.

Build host: готовый runner template не требует MSVC/JDK/IDE. C# compilation требует pinned .NET SDK только при managed build; game target — совместимый .NET runtime/app-local self-contained policy. Graph-only package не зависит от .NET. Нельзя просто копировать editor script worker path/cache: сохранить supported scalar/unary ABI, validate generation/assembly fingerprint и include native/managed target dependencies. Project-specific C++ mode требует явного Visual Studio toolchain; отсутствие SDK — early diagnostic.

Build job использует frozen authoring revision, staged sibling output, bounded worker, monotonic job ID/status/revision. UI получает Queued/Running/Done/Failed/Cancelled, после reconnect запрашивает state. Cancel не публикует половину package и не удаляет прошлый successful output. Destination должен быть вне source/cache/runner roots; publish directory выполняется только после manifest/hash/license validation, с документированным backup/rollback при существующем output. Никакого shell command из JS или произвольного post-build script.

## Квалификация F-III.3

Собрать Debug и Release одного FIII_2D_Production_Demo; запустить EXE вне Editor cwd, с закрытым Editor и без JVM/JCEF/.NET SDK для native profile. Проверить same tick-stamped inputs/seed, UI flow/HUD/animation/audio, Play/Export parity, missing deps, cancellation/failed build сохраняют предыдущую сборку, readonly install + writable user data, long/Unicode paths, licenses, второй clean cook. Clean-machine запуск и слышимость остаются отдельными фактическими проверками, а не следствием headless CTest.
