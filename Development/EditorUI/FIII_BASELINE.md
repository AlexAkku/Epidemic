# F-III.0 — аудит, baseline и технические решения

**F-III.0-GATE PASS — 21 ноября 2026.** Аудит, четыре ADR, native bootstrap fixture и короткий end-to-end baseline выполнены. Это gate подготовительного этапа; **на момент baseline F-III.1 не был начат, общий F-III-GATE не закрыт**. Ни новый Designer, ни game export не заявляются готовыми.

## Отправная точка

- Ветка `v2`, локальный HEAD и `origin/v2`: `69f8d4b692a55ad897addf0c78a4e5395ad4ed25` (`docs(editor): close F-II gate and freeze accepted profile`). `git ls-remote origin refs/heads/v2` подтвердил тот же SHA. Fetch/reset/clean/push не выполнялись. Входной `git status --short` пуст; пользовательских code changes не было.
- Авторитетная задача: `Temp/!Tasks/F-III_Implementation_Spec.md`, редакция1.0. Прочитаны текущие AGENT_RULES, FII_FREEZE, FII5_GAMEPLAY_CONTRACT, FII4_RUNTIME_CONTRACT, ASSET_PIPELINE, UI_PANEL_REGISTRY, UI_BRIDGE_CONTRACT. Сохраняются профили F-I/F-II; старые pending-фразы в исторических контрактах не отменяют итоговый FII_FREEZE.
- Принятый F-II implementation `55ab4bf`; один квалифицированный standalone image: `Temp/U/verification-images/2e86f090fd7845cf9f9c9b8ef7bec475/EpidemicEditor/EpidemicEditor.exe`. Новый Editor image не собирался: production inputs этого этапа не менялись; smoke выполнен на существующем Release EXE.
- Предыдущие 161/162 + исправленный адресный1/1 и14 inherited static diagnostics остаются историческими фактами F-II. Этот этап не переписывает их как новый полный162/162 и не отменяет static backlog.

## Фактические версии

| Слой | Локальная версия / источник |
|---|---|
| Engine | C++23, CMake project version1.1.0 (`CMakeLists.txt`); Windows x64 |
| Сборка | CMake4.3.4, Visual Studio18 2026 generator, MSVC19.51.36248.0; действующий `Temp/b/ui-validation` |
| Platform | Open IntelliJ modules253.31033.145, pinned `standalone/pom.xml` и `dependencies.lock.json` |
| Runtime Editor | JBR21.0.10+1-b1163.108-jcef; официальный архив/SHA512 pin в Resolve-Runtime.ps1; native CEF sandbox launcher |
| Java compiler | Microsoft OpenJDK21.0.7+6-LTS, `C:/Users/Akku/.jdks/ms-21.0.7` |
| Graph frontend | Rete2.0.6, area2.3.2, connection2.0.5, React19.1.1, esbuild0.25.9; `graph-web/package-lock.json` |
| Managed | SDK10.0.402, ScriptWorker target net10.0; managed C ABI v1, private worker RPC v3; не требуется native-only игре |
| Private Editor IPC | EPUI envelope v4, bounded16MiB frame/1MiB UTF-8 string/8args; DTO versions развиваются отдельно |
| Данные | Project archive/descriptor/commit1.0.0, source index1.4.0; старые1.0–1.3 readers сохранены |
| Test tooling | Python3.14.5; Run-Quiet с8GiB cap и4GiB physical/virtual reserve |

## Карта реальных owners и границ

| Текущий источник / символ | Что подтверждено и что отсутствует |
|---|---|
| `Game/Editor/include/Epidemic/Game/Editor/editor_project.h`: EditorDocument/ProjectDefinition/EditorProject | DocumentData — SceneCompositionDefinition/PrefabDefinition/GraphDefinition, Kind0/1/2 через variant index. UI/Flow/Animation/Tilemap/Material документов нет. Native validation, IDs, snapshots/history/persistence уже есть |
| `Game/Editor/src/project_archive.cpp`: Project/Encode/Decode | Archive1.0.0 с явной проверкой schema; новый вид не может безопасно появиться как UI-only JSON. Новые format readers/migrations ещё нужны |
| `Game/Editor/include/Epidemic/Game/Editor/project_folder.h`: ProjectFolder/VisualState/SpriteSheetDefinition/PrefabSpriteBinding | Sources, stable AssetId, commit-last, journal, unified Folder history; single root sprite association + optional RegionId. Multi-layer representation отсутствует |
| `Game/Editor/src/project_folder.cpp`: SetSpriteSheet/Execute/Save/Open | Typed AssetEditRequest, revision guards, validation/candidate publication, визуальный Undo/Redo и persistence. Новые mutable resource types должны продолжить этот путь |
| `Game/Editor/src/sprite_sheet.cpp`, `sprite_sheet.h` | BuildGrid/Validate/Reconcile/Pack/ExtractPbgra/ComposeAtlasPbgra/Encode/Decode настоящие CPU helpers с stable region IDs. Dedicated Sheet/Atlas editor и общий Game UV draw path отсутствуют |
| `Game/Editor/src/content_media.cpp` | WAV PCM probe/decoder8/16/24/32bit mono/stereo8–192kHz, bounded SFNT font validation; Ogg framing probe не decoder. Подмножество hardware Music helper уже (PCM16); import не означает playback |
| `Game/Composition/src/scene_composition.cpp`, `gameplay.cpp`, `graph_host.cpp` | Existing Scene/Prefab expansion, EntityService/ComponentStore, Graph scheduler, native Health/Input/Collision/Projectile/Waves. Не заменять shared gameplay test/demo-specific registry |
| `Game/Editor/src/play_session.cpp`: PlaySession::Tick/Pump/RuntimeSnapshot | Один native60Hz clock, per-activation bounded graph quantum, fixed_update и gameplay commit. Snapshot полезен debugger, может быть partial tick; committed game UI publication ещё нет |
| `Game/Editor/ui/src/editor_workspace.cpp`: EditorWorkspace::Execute | Command/Save/Undo/Play coordinator, selection и authoring-write guards; не новый owner данных |
| `tools/editor-ui-host/backend.cpp`, `java/epidemic/editor/Bridge.java` | Реальный stdio IPC v4, generation/revision checks и immutable snapshots. Новые small sections/capabilities вместо смены envelope и передачи raster bytes в polling |
| `java-intellij/epidemic/editor/platform/PlatformSession.java`, `ScriptWorkspace.java` | Одна PlatformSession/FileEditor/ToolWindow; native command43 Arena, queued import/assignment, ordinary C# source. Registered UI palette/timeline/build panels сами по себе не F-III implementation |
| `java/epidemic/editor/RuntimeGameView.java`, `java/epidemic/u1/NativeViewport.java`, `native_viewport.cpp`, `native_scene_preview.h` | Game keyboard/world-pointer transport, focus-loss reset, independent HWND/surfaces, Resources leases. Нет native widget hit-test/capture/focus/navigation/IME; PreviewSprite не передаёт UV rect, whole image thumbnail не завершённый sheet renderer |
| `EngineRuntime/Renderer`, `Support/Presentation/renderer.cpp/.h` | Real native D3D11/D2D/DirectWrite; Texture/Rect/Text/Paragraph/transforms/clip. Missing shared layer/material/UI compiler, portable font collection и glyph policy |
| `EngineRuntime/Animation`, `Support/src/runtime_support.cpp` | Runtime animator/pose/event/lifetime contracts; reference evaluator синтезирует pose, support evaluator выдаёт default transforms. Нет 2D sprite clip/controller authoring и sampler в Arena Play |
| `EngineRuntime/Audio`, `Support/src/runtime_support.cpp`, `Presentation/sound.cpp`, `music.cpp` | Real audio interfaces/registry/mixer, generic state-only ReferenceAudioBackend; отдельно настоящий XAudio2 helper. Session integration authored clips/mixer/UI events и bounded music streaming отсутствуют |
| `EngineRuntime/Support/Presentation/host.cpp/.h` | Native Platform window/event pump уже есть. WindowEvent.text — char, синтезированный из keycodes: недостаточно Unicode/IME для самостоятельного UI Input |
| `Game/Composition/CMakeLists.txt`, `example/vertical_slice.cpp` | Native-only EpidemicCompositionExample действительно собирается/исполняется, но HeadlessBackend и встроенная composition, не package-consuming game runner |
| `tools/editor-ui-host/Build-Standalone.ps1` | Проверенная поставка Editor, official JBR/JCEF/licenses/offline caches. Project template — native NewFolder с пустой Scene + отдельный Arena action; game templates/cook/manifest/export job/runner target отсутствуют |

Ownership chain: **Platform drafts → private Bridge → EditorWorkspace → EditorProject/ProjectFolder → immutable compiled resources → C++ Runtime/Scene/Gameplay → native Renderer/Audio**. Export должен читать те же compiled resources; Java/JCEF не попадает в game target. UI Designer не вводит вторую Entity/clock/VM/audio/material модель.

## Точная функциональная карта

| Подсистема | Implemented / Limited / Missing | Проверяемое основание |
|---|---|---|
| Native Arena/Graph/Scene Play | Implemented в F-II профиле | Gameplay CTest, native sample fixture и packaged production Arena smoke |
| Audio | Limited: XAudio2 helpers реальны; authored Play integration Missing | Presentation test прошёл **аппаратную ветку без SKIP**: load/play/pause/end, parser/failure; слышимость, device-lost и authored Play audio не проверялись |
| 2D Animation | Missing; generic animation framework Limited для этой задачи | RuntimeAnimationTests PASS подтверждает contracts, не sprite frame playback |
| Font rendering | Limited: системный Segoe UI через DirectWrite | Real renderer code/существующая Game surface; asset font collection/portable glyph pipeline Missing |
| Runtime Game UI | Missing | Нет document model/layout/binding/router/committed UI publication; Game Inspector и shell panel их не заменяют |
| Standalone game runner | Missing; native composition link Implemented | Native-only console example build/CTest PASS; нет game package entry/readers/shared schema/render adapter |

Основные риски закрываются минимальными vertical slices **до широкого batch**: F-III.1 — schema transaction→Save/Open→committed native widget draw/binding/input; F-III.2 — layer UV→sprite sampling и WAV→AudioRuntime→XAudio2; F-III.3 — shared reader→native Host→package без JVM. Missing-link карта и конкретный будущий CLI — в Export ADR. Это запланированные работы соответствующих блоков, не скрытые PASS или текущие технические блокеры аудита.

## Принятые ADR

- [DATA](FIII_DATA_ADR.md): каждый mutable type получает native owner, explicit version/ID, storage/history/dependencies, migration и reader. UI Doc/Flow — новые DocumentKind; sprite layers продолжают visual owner.
- [RENDER](FIII_RENDER_ADR.md): один native draw/layout/text/input contract для Scene/Game/Export, UV/material/clip, owner threads и leases.
- [AUDIO](FIII_AUDIO_ADR.md): адаптация существующего XAudio2 к одному AudioRuntime; WAV profile, streaming/lifetime/no-device/UI events.
- [EXPORT](FIII_EXPORT_ADR.md): prebuilt runner templates, separate C++ profile, optional managed target, deterministic cook/typed closure/atomic cancellation/licenses.

UI Document roundtrip на этом этапе условен в задании («если уже безопасно реализуем»). Сейчас archive/variant/validator его не поддерживают. Не добавлен фиктивный document kind или sidecar; вместо этого исполнен настоящий authoring roundtrip существующего Graph. UI transaction vertical остаётся первым шагом F-III.1.

## Fixture и фактически выполненные проверки

Общая [FIII_2D_Production_Demo](../../Samples/FIII_2D_Production_Demo/README.md) сохранена в source tree: portable descriptor/commits, native Arena documents,3 PNG/immutable cooked images и исходный C# sample. Нет UI mock или Java simulation. Native creation/import/assignment/Save через Bridge; отдельный backend открыл копию и исполнил Graph Rename→Save→Close→Open (тот же ID), Arena Play/Pause/Step(+1 tick)/Stop. C# source сохранён, но на этом этапе заново не компилировался/не регистрировался. Полный F-III demo ещё предстоит расширить без создания второго проекта.

| Проверка этого этапа | Фактический результат |
|---|---|
| Native-only CompositionExample build/link | PASS; JVM/JCEF не участвуют, проверен реальный native target |
| Адресный native CTest | **11/11 PASS,14.46s**: Gameplay, RuntimeAudio/Animation, Presentation, CompositionExample, Editor Write/ReadPlay/DemoEdit/DemoReadPlay, SheetCore/SpriteHot |
| IPC v4 adversarial | PASS16cases на packaged Release backend |
| Source-spec catalog | PASS38canonical+8on-demand,325fields,77schema groups/570metadata fields |
| ArchitectureFreezeSelfTests + ManagedArchitectureTests | **2/2 PASS**; проверены запрещённые edges и production managed projects |
| Packaged Release Editor smoke | PASS Graph/JCEF/native bridge/security/lifecycle, Console/Problems, production Arena, F-II Health/Wait/Step/Stop; surfaces=0, owned launcher/CEF завершены. Architecture+smoke batch150.36s |
| Новый FiiiBaselineTests | PASS create и verify,7.99s; javac21 `-Xlint:all` без diagnostics, два backend процесса, реальные asset jobs и native commands |
| Audio output branch spike | PASS, тест0.95s; **нет no-device SKIP**, hardware cursor/state transitions проверены; это не ручная слышимость |
| UTF-8/links/fixture integrity/diff | PASS6documents/9local links/17fixture files, без machine paths в binary data; git diff --check PASS. Test helper дополнительно прошёл javac `-Xlint:all -Werror`. Production код и pipeline checks не ослаблялись |

Первый временный orchestration batch ошибочно ссылался на отсутствующий ArchitectureFreezeCheck.cmake: FAIL команды, не дефект engine; пройденные11tests/IPC/catalog сохранены, повторены только штатные architecture tests и ещё не запущенный smoke. Первый запуск fixture Java получил неверно разобранный PowerShell `-Djava.awt.headless=true`; после quoting проверка create/verify прошла. Ни один из этих FAIL не помечен «историческим» или успешным запуском. В первом build/native/IPC batch minimum free physical/virtual17.39/16.35GiB; лимит job8GiB и reserve4GiB соблюдены, тяжёлые jobs выполнялись последовательно.

## Воспроизводимые команды

Из корня репозитория, в PowerShell. Долгие команды запускать через `Development/AgentsRules/Scripts/Run-Quiet.ps1 -Name <name> -Command '<command>' -ShortOutput` с принятой ресурсной политикой. Команды ниже соответствуют существующим targets/тестам; не запускать U8 full suite ради F-III.0.

```powershell
cmake --build Temp/b/ui-validation --config Debug --target EpidemicCompositionExample --parallel 3
ctest --test-dir Temp/b/ui-validation -C Debug -R '^(EpidemicGameplayTests|EpidemicRuntimeAudioTests|EpidemicRuntimeAnimationTests|EpidemicPresentationTests|EpidemicCompositionExample|EpidemicEditorWriteProject|EpidemicEditorReadPlayProject|EpidemicEditorDemoEdit|EpidemicEditorDemoReadPlay|EpidemicEditorSheetCoreTests|EpidemicEditorSpriteHotTests)$' --output-on-failure --no-tests=error
ctest --test-dir Temp/b/ui-validation -C Debug -R 'Epidemic(ArchitectureFreezeSelfTests|ManagedArchitectureTests)' --output-on-failure --no-tests=error
$editor = Join-Path (Get-Location) 'Temp/U/verification-images/2e86f090fd7845cf9f9c9b8ef7bec475/EpidemicEditor'
python tools/editor-ui-host/tests/test_protocol.py "$editor/app/native/EpidemicEditorBackend.exe"
python tools/editor-ui-host/tests/test_catalog.py
$owned = Start-Process -FilePath "$editor/EpidemicEditor.exe" -ArgumentList '--smoke' -WindowStyle Hidden -PassThru
$owned.WaitForExit()
if ($owned.ExitCode -ne 0) { throw 'Editor smoke failed' }
```

Standalone packaging остаётся штатным: `& tools/editor-ui-host/Build-Standalone.ps1 -JdkRoot 'C:/Users/Akku/.jdks/ms-21.0.7' -Configuration Release -SideBySide -Smoke`. Для уже актуальных native outputs допустим `-NativeReady`; после production native changes он не заменяет сборку. Maven/JBR/CEF/npm pinned caches/licenses нужны для offline packaging. Эту packaging команду в F-III.0 заново не запускали.

Новая fixture regression (только копия, не эталон):

```powershell
$jdk = 'C:/Users/Akku/.jdks/ms-21.0.7'
$classes = Join-Path (Get-Location) '.ai/fiii-fixture-classes'
$copy = Join-Path (Get-Location) ('.ai/fiii-demo-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Force $classes | Out-Null
Copy-Item -LiteralPath 'Samples/FIII_2D_Production_Demo' -Destination $copy -Recurse -Force
& "$jdk/bin/javac.exe" --release 21 -encoding UTF-8 -Xlint:all -cp "$editor/app/lib/epidemic.jar" -d $classes tools/editor-ui-host/tests/FiiiBaselineTests.java
if ($LASTEXITCODE) { throw 'javac failed' }
& "$editor/runtime/bin/java.exe" '-Djava.awt.headless=true' -cp "$classes;$editor/app/lib/epidemic.jar" FiiiBaselineTests verify "$editor/app/native/EpidemicEditorBackend.exe" $copy '.ai/fiii-demo-logs'
if ($LASTEXITCODE) { throw 'fixture regression failed' }
```

Для clean native configure поддерживается generator `Visual Studio 18 2026`, root `BUILD_TESTING=ON`, `EPIDEMIC_BUILD_RUNTIME=ON`, `EPIDEMIC_BUILD_FRAMEWORK=ON`, `EPIDEMIC_BUILD_MANAGED_BRIDGE=OFF`; полный рабочий профиль — `Invoke-Dev.ps1 -Action Test -Profile full`, не сокращённый host CMake с BUILD_TESTING=OFF. Настройки не менялись, новый full run не заявляется.

## Выход этапа

Блокеров **F-III.0 нет**. Новые владельцы/версии, Render/Text/Input, Audio и Export путь назначены; gaps конкретно переданы F-III.1–3. Следующая стадия F-III.1 требует отдельного запуска. Без Computer Use, push и изменений production Runtime/UI. Проверки новых функций и ручной gate F-III.1 этим результатом не заменяются.

## Продолжение baseline

В F-III.1 та же fixture перенесена в `Samples/` для соблюдения managed ownership и расширена UI документами/Font asset. Исторический F-III.0 PASS не является результатом этих новых функций. Текущий статус: [FIII1_REPORT](FIII1_REPORT.md), [ручная приёмка](FIII1_MANUAL_QA.md).
