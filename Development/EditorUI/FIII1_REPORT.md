# F-III.1 — Game UI Designer

23 ноября 2026. Отправная точка: `f9fd6d4` (F-III.0). **Реализация и автоматическая квалификация завершены с прежним static backlog. F-III.1-GATE: AWAITING MANUAL ACCEPTANCE.** Подтверждение владельца требуется после ручной проверки нового Release-образа. F-III.2 не начат.

## Реализация

- Native UI Document/Flow v1, DocumentKind 3/4; EditorProject/EditorWorkspace владеют данными, транзакциями и Undo/Redo. Archive v2 включается для новых документов; reader сохраняет поддержку старого archive v1. Java декодирует DTO и хранит только selection, drafts и presentation gestures.
- Canvas/Hierarchy/Palette/Inspector, native move/resize/rotate/snap, grouping, clipboard, reparent, profiles, typed image/font/region/binding/action pickers; отдельный UI Flow FileEditor. Layout и UI-команды рисования общие для Canvas и Game View. Работа с файлами и history проходит существующий bridge/Workspace.
- Canvas, Panel, Text, Image/9-slice, Button, Progress, Slider, Checkbox, Dropdown с popup, Input, Scroll, H/V/Grid и reusable templates. HealthBar используется в HUD и Pause с разными bindings.
- C++ Session владеет flow stack, focus/capture и состоянием контролов. UI input идёт раньше gameplay input. Java не содержит игровой цикл, счётчик игрового времени, Money/Health/Entity store или вторую Graph VM.
- Game UI читает отдельную committed publication после завершения native tick. Во время debug partial tick остаются последние согласованные значения с явной пометкой. Мутирующие UI действия выполняются C++ Runtime на следующем fixed tick. Отказ записи сбрасывает локальное значение контрола к authoritative binding.
- Main Menu/HUD/Pause/Game Over и reusable HealthBar создаются обычной командой Create Game UI Starter. Переходы, overlays/back, OnEnter/OnExit, зарегистрированные события, UI Signals, native операции и покупка используют действующий runtime. Покупка проверяет средства, занятое место и cooldown.
- Настоящие импортированные TTF/OTF загружаются в DirectWrite из cooked bytes; Noto Sans с кириллицей закреплён SHA512 и OFL. Это project asset; IDE/JDK не является владельцем игрового шрифта. Полный источник и контрольные суммы: `tools/editor-ui-host/resources/epidemic/editor/fonts/README.md`.

## Политики v1

Native limits: 512 widgets/document, 128 styles, 64 screens/flow, 256 transitions, 64 уровня hierarchy/template nesting, 4096 draw nodes и 1 MiB encoded UI document/frame. Циклы и неизвестные major versions отвергаются. Автоматические переходы имеют bounded budget; unreachable/dead-end/automatic-cycle diagnostics показываются отдельно.

Sizing — deterministic native anchors/pivot/constraints с fit/letterbox адаптацией viewport. Stretch использует anchor rect (при совпадающих Min/Max — весь parent); width/height в этом режиме являются signed offsets, в Fixed — неотрицательными размерами. Content Text использует консервативную ячейку 1 em на Unicode codepoint и высоту 1.5 em; реальное начертание/wrap/ellipsis выполняет DirectWrite. Это не browser/CSS layout. Scroll axis и Progress fill direction задаются в Inspector. Focus сбрасывается при переходе экрана; Back возвращает экран без сохранения старого capture. Input v1 хранит placeholder в control-specific options (у Dropdown это список choices), без смены формата; placeholder показывается только для пустого поля без фокуса и не становится значением. Input commit — Enter, cancel — Escape; one-way Input read-only, two-way запись требует совместимого native field.

UI ресурсы закрепляются cooked key на Play session; Move сохраняет Asset ID. Missing resource выдаёт конкретный document/widget reason. Shared style/theme и template — часть той же native модели; отдельных авторитетных JSON в Java нет.

Общая demo-fixture перенесена целиком в `Samples/FIII_2D_Production_Demo`. Причина: `.cs` внутри `Game/` нарушал существующий managed ownership preflight. Проверка сохранена без исключений; project identity, внутренние пути и исходники не меняются из-за переноса.

## Проверки

Выполнено:

- Debug build: native UI, Gameplay и `EpidemicEditorChecks` — PASS.
- Адресный CTest: **11/11 PASS** — UI Write/Read в отдельных процессах, Gameplay, Editor Core, Workspace, Scene View, Folder Create/Reopen/Recovery, Architecture Freeze и Managed Architecture.
- Native UI тесты: schema/unknown version/UTF-8, anchors/pivot/layout/constraints/templates, focus/Tab/Shift-Tab, slider/checkbox/dropdown/input, bound Input после Tab, bounded flow cycles, native purchase/cooldown, UI→Graph event на tick, history, Save/Open, Pause/Pump/Step и authoring isolation.
- Компиляция Java product against IntelliJ modules, включая финальную packaged compilation — PASS (две прежние deprecation/removal warnings).

Дополнительно выполнено 23 ноября:

- Canonical demo расширен через production IPC (font import, native UI Starter, Save) — PASS, 12.61 s. Данные не редактировались вручную.
- Финальный IPC verify → Open в новом процессе → исходный Arena roundtrip в третьем процессе — PASS, 9.62 s. Проверены widget CRUD/history/stale rejection, native WASD key-up, начисление currency ровно один раз, Health→Game Over, Restart с новым session ID без изменения authoring, Pause/Resume/Stop, shared Font/Image и отказ PNG в качестве Font.
- Полная Debug-сборка — PASS (810.22 s). Полный CTest: 162 PASS, UI Write FAIL и зависимый UI Read NOT RUN (360.34 s): новый тест placeholder был связан с библиотекой, собранной до последнего изменения. После согласованной адресной пересборки UI core/test (120.26 s) обе UI проверки — PASS (3.22 s). Остальные 162 не повторялись: их функциональные входы не менялись. Дополнительные UI-регрессии проверили 1280×720 / 1920×1080 / 2560×1080, повторяемость layout, parent clip hit-test, disabled Button и placeholder без загрязнения введённого текста.
- Повторный static analysis шести native TU: UI core — PASS (127.90 s); пять consumers — FAIL из-за 22 уникальных сочетаний location/check в существующем коде и MSVC. Новых диагностик в UI core, UI validation, UI presenter, новых JNI entry или тестовых функциях нет. Это не общий static PASS.
- Для 18 project source locations проверено наличие соответствующей строки в исходном HEAD `f9fd6d4`: scene_state signed bitwise; renderer UINT→float; SceneComposition move/exception specs; thumbnail-cache parameters; CreateDocument/EditorDocument exception escape; Graph branch clone; старые JNI grid loops/parameters/switch. Отдельно — MSVC xfilesystem_abi enum cast. Checks/warnings-as-errors сохранены. Более широкий первоначальный Verify-Changed Fast также завершался FAIL; исторический backlog не скрывается.

Последний UI core static analysis — PASS (91.83 s). Повторный test TU — FAIL только из-за девяти прежних header diagnostics (12.25 s), без сообщений на новых тестовых функциях.

Native standalone Release build + полный SDK smoke — **PASS (376.46 s)**. После последней Java-коррекции финальный packaged build + полный SDK smoke — **PASS (276.75 s)**; native backend идентичен проверенному IPC-образу по SHA256. Пройдены F-I/F-II-регрессии, настоящий UI FileEditor/DirectWrite font, два независимых HWND, close/reopen, **100 закрытий preview с освобождением native surfaces**, crash/reconnect с теми же FileEditor view instances и штатное закрытие проекта/редактора (`surfaces=0`, no fatal Platform diagnostics). Проверка выполнена через штатный SDK/API smoke, без Computer Use. Исправлены ожидание native idle перед созданием font folder, удаление orphan UI drafts после удаления виджета и тестовое закрытие всех копий UI документа; backend idle guard не ослаблялся. SDK отдельно прошёл invalid width draft → hierarchy Delete → Undo → Save: исходный native width сохранён, invalid значение не опубликовано и Save не блокируется.

Packaged backend (тот же неизменённый native-код) дополнительно прошёл IPC verify → новый процесс reopen → новый процесс Arena regression — **PASS (8.76 s)**. Прежние build-tree проверки не подменяют этот packaged roundtrip.

Git staged diff check и проверка соответствия staged SHA512 font/license рабочим файлам — PASS. Оригинальные license bytes с upstream whitespace и font bytes сохранены как immutable binary artifacts через scoped `.gitattributes`; source checks не отключались.

## Сборка для ручной приёмки

```powershell
& 'D:\MyProjects\Epidemic engine v2.0\Temp\U\verification-images\82fe4c19e1ae41c9943d990f5c79b2b5\EpidemicEditor\EpidemicEditor.exe'
```

Это новый проверенный образ. `Temp/U/distribution` и прежний ярлык могут указывать на принятую F-II сборку. Полная инструкция: [FIII1_MANUAL_QA](FIII1_MANUAL_QA.md). Исходный demo: `Samples/FIII_2D_Production_Demo`; проверять отдельную копию.

## Acceptance matrix

| ID | Автоматическое подтверждение | Статус |
|---|---|---|
| UI-01 | Native Write/Read + packaged IPC Save/Open в новых процессах | PASS |
| UI-02 | Native history + IPC widget registry/CRUD/group/copy/stale checks | PASS |
| UI-03 | Native 1280×720, 1920×1080, 2560×1080, повторяемый encode/layout | PASS |
| UI-04 | Native nested layouts, constraints и clipped child hit-test | PASS |
| UI-05 | Native mouse/keyboard/focus/capture, disabled Button без action | PASS |
| UI-06 | Native Flow + packaged MainMenu/HUD/Pause/Resume/GameOver/Restart | PASS |
| UI-07 | Committed native bindings, typed rejection, authoritative currency | PASS |
| UI-08 | Native Purchase funds/space/cooldown и запрет повторной покупки | PASS |
| UI-09 | Реальный imported Noto/DirectWrite + Unicode/native Input/placeholder | PASS; физический IME pending |
| UI-10 | Native/IPC Stop и Restart не меняют authoring revision/data | PASS |
| UI-11 | SDK independent HWND, 100 close lifetimes, reconnect, surfaces=0 | PASS |
| UI-12 | Native invalid schema/size/parent/type, history/stale rejection + SDK invalid draft/Delete/Undo/Save | PASS; ручной dirty/close UX pending |

Визуальный owner gate не закрыт автоматической матрицей. Функциональных технических блокеров передачи на ручную проверку нет. Aggregate static остаётся FAIL по указанному историческому backlog; эти сообщения не подавлены и не объявлены PASS.

Ручные DPI/IME/визуальная оценка остаются NOT RUN до подтверждения владельца. Windows game runner/export относятся к F-III.3–4; текущий Game View не выдаётся за отдельный game distribution.


## Разбор ручной проверки 26 ноября 2026

Отправная точка исправлений: `c8994bd`. Владелец подтвердил пункты 1–3, 5, 7, 8 и 10 основной инструкции. Пункты 4, 6, 9 и 11 требуют повторной приёмки исправлений; 12 уточнён, 13 и далее ещё NOT RUN. **F-III.1-GATE остаётся AWAITING MANUAL ACCEPTANCE; F-III.2 не начат.**

Исправлено:

- Project Explorer обновляет ограниченную файловую проекцию проекта в фоне раз в секунду, без переключения Show Internal и без authoring-транзакции. Видны внешние пустые папки, C# и неподдерживаемые файлы. Зарегистрированные Content assets не дублируются. Открытие неподдерживаемого файла выдаёт понятную ошибку; обход внешних каталогов через links запрещён, служебные каталоги исключены.
- Graph Save последовательно сбрасывает drafts открытых редакторов и ждёт предыдущую native мутацию. Подключённый literal больше не сохраняет скрытый draft; draft переносится на новую revision только при неизменившемся исходном native значении. Настоящие конфликты revision и невалидные видимые значения продолжают блокировать Save. В SDK исправлены неверный PortKind нового теста и доставка smoke-only read-only отчёта во время запроса; production allowlist и guards не ослаблены. Старый native sprite pixel-test теперь измеряет геометрию по сглаженному краю, сохраняя проверку точного interior color и прежнюю погрешность пропорций; измерение только непрозрачных пикселей давало ложный FAIL на 219×108 вместо покрываемого 221×110.
- UI Palette/Inspector/Hierarchy принадлежат активному FileEditor, а не глобальной selection другого документа. Новый UI Document хранит собственный native DTO; Add, double-click и drag/drop используют его document ID. Кнопка Add использует выбранный контейнер или родителя выбранного виджета.
- UI Hierarchy перенесена в самостоятельную левую Tool Window рядом с Navigation, при первой регистрации скрыта. Добавлены ПКМ Add/clipboard/group/align; команды используют существующий native workspace. Pivot X/Y получили явный отдельный раздел с обозначениями 0 / 0.5 / 1. Подробный рецепт resize/pivot и повторной проверки находится в конце ручной инструкции.

Проверка тиков: native replay пяти одинаковых Entity с общей Input-based damage-схемой прошёл, включая разный wall-clock pacing, повторные explicit/autostart запуски и завершённые tick boundaries. Это подтверждение проверяемой fixture, а не воспроизведение неизвестного пользовательского проекта. Нормальное выполнение одинакового урона по одному экземпляру в разные завершённые тики **не принимается как контракт**. Step to Node и breakpoint могут оставить debugger на частичном тике; UI binding читает последнюю committed publication. Канонический gameplay snapshot публикуется после завершения native тика; Java не владеет временем, scheduler или Graph VM. Подробный контракт добавлен в FIII_DATA_ADR.

Текущие адресные проверки: native Gameplay replay — PASS (11.42 s); Java registry/Recent — PASS (47 panels, 77 schemas / 570 fields); проверка изменённых UI файлов через Impeccable detect — без находок. Предыдущие неуспешные SDK прогоны не считаются PASS. Итоговая standalone Release упаковка и полный штатный SDK smoke — **PASS (360.02 s)**. Проверены внешние пустые Content/обычные папки и файлы без ручного refresh, unsupported open, Graph inline Save/rebase/hidden drafts, новый вручную созданный UI Document при чужой global selection, sidebar hierarchy Delete/Undo/Save, пять Input-based Entity с Health=93 на одном native tick, UI native DirectWrite/lifecycle, 100 close cycles, reconnect и shutdown surfaces=0 без owned launcher/CEF процессов. CEF sandbox/CSP и прежние managed/asset/Scene/Graph регрессии этого SDK также прошли. C++ production в этом исправлении не менялся; полный CTest и прежний static backlog заново не квалифицированы.
