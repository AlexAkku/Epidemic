# F-III.1 — текущий отчёт

29 ноября 2026. Отправная точка этой доработки: `d8455c6`. **F-III.1-GATE: AWAITING MANUAL ACCEPTANCE. F-III.2 не начат.** Владелец подтвердил прежние проверки запуска, Explorer, Graph authoring/Save, базового создания виджетов, Move/Resize, pivot и profiles; повторять их целиком не требуется. Активная [ручная инструкция](FIII1_MANUAL_QA.md) переписана и содержит только исправления и ещё не принятые сценарии.

## Реализация

Native UI Document/Flow v1 и archive v2 сохраняют единственного C++ владельца: Project/Workspace/history, layout, UI runtime input/bindings/actions, Flow stack и игровой clock. Java хранит DTO, selection, drafts и gesture preview. MainMenu/HUD/Pause/GameOver и reusable HealthBar создаются production-командой Starter. Noto Sans/DirectWrite используют импортированный cooked font с закреплёнными SHA512/OFL. Authoring Save не сохраняет runtime значения. Windows runner/export остаются F-III.3–4.

Исправления текущего review:

- Double-click по категории UI Palette раскрывает её и не создаёт последний выбранный Widget. Add и DnD доступны только для листовых типов.
- Новая UI Document привязывает Palette/Inspector после завершения регистрации FileEditor; предусмотрено разрешение active file identity до доступности Editor instance. Это исправляет пустую Palette при первом открытии, а не только чужую global selection.
- UI Flow получает собственную Palette Add Screen/Add Transition. Inspector редактирует entry/выбранный экран/переходы, не добавляет Widgets. Выбор экрана на Canvas меняет его Inspector.
- UI Inspector показывает поля по Widget kind: Canvas/layout, текст/шрифт, изображения, controls/value, actions, templates. Action-specific targets отображаются после выбора действия. Font/Image и режимы показывают native назначение, включая эффективные shared-style assets. Категории сворачиваются с сохранением состояния на тип элемента; прокрутка ускорена.
- Scalar Inspector Scene/Prefab группирует native descriptors по компоненту, сохраняет field draft/history/override semantics. Components/Resources сворачиваются; недоступные группы действий скрыты. Scene Tools подключена к native selection/fields/commands вместо F2 gallery. Корень Scene не получает вымышленных параметров.
- Scene и Prefab имеют разные контексты Tool Windows: Prefab Editor не подмешивается к сцене. Scene Hierarchy вынесена в отдельную левую свёрнутую Tool Window; UI Hierarchy сохраняется рядом.
- Code Properties подключена к active C# editor: read-only имя/путь/UTF-8/длина/Saved-Modified, managed build state и project registered type count. Значения компонентов по-прежнему редактируются через Prefab/Scene Inspector. **LSP symbol properties/редактирование C# деклараций через Code Properties не реализованы** и явно оставлены backlog, а не помечены завершённым F4.

## Исполнение нескольких Entity

Владелец принимает последовательное нанесение урона в его проекте как неблокирующее ограничение. Не устанавливается константа «один тик на Entity» и не заявляется локализация причины конкретного проекта. Существующая five-Entity fixture действительно исполняет повреждение в одном native tick; это не общий barrier contract для любых независимых Graph activation.

Зафиксирован [контракт в FIII_DATA_ADR](FIII_DATA_ADR.md): отдельные activation/VM/budgets/wait/due; committed tick snapshot может содержать A=93/B=100, если B получает эффект позже. Визуальная одновременность не является тестом детерминизма. Для атомарного AoE нужна одна native gameplay операция/транзакция над всем набором целей; универсальный batch API здесь не вводится. Runtime checkpoint/replay потребует scheduler/VM continuation/event state, а не только ComponentStore. Java не вводит второй игровой цикл. Production scheduler и native регрессии не менялись.

## Проверки

- Семантический review изменённых Java/resources/test файлов выполнен. Исправлены независимость collapse от динамической visible-группы, область Image tint и active source metadata.
- Impeccable detect изменённых UI файлов: PASS, `[]`. Computer Use не использовался.
- Первый compile остановился на неверном method reference в anonymous listener; исправлено на `PlatformSession.this`. Это не PASS.
- Промежуточный packaged SDK — PASS (321.21 s). Проверки включают Font/Image native assignment/retained picker, Canvas-vs-Button fields, collapse/selection, first new UI owner, category double-click и Flow palette.
- Адресные Java registry/sections и Recent: PASS (47 panels, 77 schemas/570 fields; collapse защищён от native visibility refresh, Recent canonical/Unicode/restart/missing).
- Финальная standalone Release сборка и полный штатный SDK smoke — **PASS (328.07 s)**. Пройдены C# Source/Code Properties, Scene/Prefab context и отдельная Scene Hierarchy, Graph/asset/scalar regressions, typed UI Inspector/resource assignments/categories, UI Flow palette, native DirectWrite/independent HWND, 100 UI lifetimes, reconnect и shutdown с surfaces=0. Wrapper подтвердил отсутствие owned launcher/CEF процессов после завершения. Две прежние Java deprecation/removal warnings сохранены. Полный CTest не перезапускался: C++ production не менялся. Историческая native квалификация `c8994bd`/`d8455c6` сохраняется, но не выдаётся за текущий rerun. Исторический aggregate static FAIL/backlog в прежних consumers и MSVC не исправлялся и не подавлен.

## Сборка для ручной приёмки

Проверенный образ:

```powershell
& 'D:\MyProjects\Epidemic engine v2.0\Temp\U\verification-images\e598bacfa8e44d19bbc9701607439275\EpidemicEditor\EpidemicEditor.exe'
```
 Старый ярлык и `Temp/U/distribution` могут указывать на принятую F-II сборку; используйте конкретный EXE. Полная актуальная инструкция: [FIII1_MANUAL_QA](FIII1_MANUAL_QA.md).

## Оставшееся

Ручная приёмка новых Inspector/Palette/context и ещё не проверенных UI runtime/Flow/style/binding/close сценариев. Физические DPI/IME и второй монитор — отдельно NOT RUN до проверки владельцем. Native AoE atomic batch и полноценный runtime checkpoint/replay — будущие задачи при появлении соответствующего project requirement; текущая доработка их не имитирует. LSP Code Properties — явный backlog. F-III.2 не начинается до закрытия текущей приёмки.
