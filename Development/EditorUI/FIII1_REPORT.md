# F-III.1 — текущий отчёт

Обновлено 1 декабря 2026. Отправная точка батча: `80432de`. **F-III.1-GATE: AWAITING MANUAL ACCEPTANCE. F-III.2 не начат.** Полные сценарии не переводятся в PASS по частичному или только автоматическому покрытию.

## Исправления

- Standalone больше не показывает встроенную SDK Project со служебным container вместо игрового Project Explorer. Reset panel layout явно показывает собственные группы.
- Palette/Inspector выбираются по активному экземпляру FileEditor, включая floating Window и смену фокуса между двумя UI документами. Listener фокуса освобождается с сессией; закрытая view не удерживается активной ссылкой.
- Escape в сфокусированном scalar-поле UI Inspector теперь возвращает native значение, убирает draft и красную рамку. Ранее refresh пропускал поле с фокусом: ошибочный текст оставался виден после логической отмены. Cancel drafts использует тот же явный refresh.
- Font/Image picker показывает effective ресурс общего Style из уже существующего native Draw DTO. Java не вычисляет наследование стилей. DTO exposes существующие image/font fields, wire version и число полей не менялись. Preview разбирается один раз на picker, не на каждый ресурс списка.
- Верхние Play/Stop допускают transient Loading после focus-loss input-reset/blur и используют существующую native runtime queue с проверками connection/generation/session/capabilities и script trust. Play сохраняет flush UI drafts. Второй игровой цикл или источник времени в Java не добавлен.
- Постоянный native тест GraphSignalRoundtrip исполняет настоящий attached Prefab Graph: Event → Send UI Signal → modal Pause. Это не подмена прямым Session::Signal. Stop не меняет authoring.
- Сохраняются принятые ранее исправления texture upload до Renderer::Begin, Button image/tint, Fit viewport, Flow click/hit-test/Undo и Enter commit.

## Завершённый блок B1 — opacity и два dirty документа

30 ноября 2026, базовый коммит `54d5e65`, образ `1fa41966a60d4d1abc320844c071cffc`, собственная QA-копия. **B1 CU PASS**, продуктовых дефектов не найдено; код и автотесты в этом блоке не менялись.

- UI/QA Visual, Image mode 2: opacity 1→0.5 делает подложку/сетку видимой; 0 полностью скрывает изображение; Undo возвращает 0.5. Это визуальная проверка самого свойства opacity, отдельно от alpha PNG.
- Visual оставлен dirty (revision 17, opacity=0.5). Во втором UI/QA Remaining перемещён Shared A: x/y 100/100→152/136, revision 19, dirty.
- Закрытие только Remaining → Discard Document: Remaining после reopen возвращается к revision 14 и исходной позиции. Visual остаётся Unsaved, opacity=0.5, revision 17.
- Visual сохранён, редактор штатно закрыт, запущен новым процессом. Visual показывает полупрозрачное изображение без dirty, Remaining — исходную позицию кнопки без отброшенной правки. Изоляция двух dirty UI Document и сохранение результата **CU PASS**.
- Region/Nine Slice, reusable combined workflow и прочие оставшиеся части не затронуты. Их статусы не изменены.

## Завершённый блок B2 — runtime HUD/Inspector и новый процесс

База `e2e8d48`, тот же образ и QA-копия, новый процесс после B1. **CU PASS** для описанных подчастей, код не менялся.

- Назначен и сохранён штатный UI/GameFlow. Play → MainMenu: session 1, native tick 0, Player Health=100. «Начать» открывает HUD и запускает native время.
- Одно «Получить урон · 7»: HUD, подпись Player и Runtime Inspector points показывают 93. Перед следующим точным начислением HUD и Inspector currency показывают 35; один «Получить 25» даёт 60 в обоих представлениях. Ранний отдельный клик во время боя не используется для доказательства ровно +25: параллельно поступали native награды за врагов.
- Pause открывает modal overlay и фиксирует tick 1401. «Продолжить» возвращает HUD и Running. После последующей Pause tick 3396, Stop завершает session, entities=0. Таким образом новый процесс прошёл MainMenu→HUD→Pause→Resume→Stop.
- Покупка при currency=60 уменьшила его до 35; повторная покупка спустя более 600 ticks показала красный отказ и оставила 35. Точная причина blocked-space и отсутствие лишнего созданного Entity отдельно не доказаны: количество transient projectiles менялось. Этот остаток пункта 15 не объявлен полным PASS.
- Следующий Play: session 2, tick 0, Inspector points=100/currency=0. Предыдущие runtime 93/35 не перенесены. Stop снова даёт entities=0. Прямая authoring isolation остаётся дополнительно покрыта native тестом предыдущего батча.
- Partial breakpoint, физический blur с удерживаемой клавишей и остальные NOT RUN не затронуты.

## Завершённый блок B3 — reusable authoring → live UI

База `878076c`, тот же образ и QA-копия. **B3 CU PASS** для reusable workflow пункта 10; combined Style/image сценарий 22 отдельно не закрыт. Продуктовых дефектов не найдено, код не менялся.

- В настоящем source Progress Bar HealthBar изменён foreground #FF85C88A→#FFFF00FF. В UI/HUD и UI/Pause сразу виден magenta цвет. Корневой Canvas не редактировался.
- Undo возвращает source к зелёному, Redo — к magenta. Save → закрытие source FileEditor → reopen сохраняет magenta и clean state.
- Live session 3: HUD рисует magenta HealthBar, после damage значение и заполнение меняются 100→93; Runtime Inspector points=93. Pause рисует такой же новый цвет, но собственное значение 100.
- Значение Pause=100 ожидаемо: исходный UiStarter намеренно задаёт экземпляру Maximum Health binding maximum/maximum, HUD — points/maximum (`Game/Editor/example/ui_sample.h`). Это подтверждает независимые instance bindings, а не зависший Health.
- Stop завершает session, entities=0. Save/Open reusable другим backend процессом уже AUTO PASS в предыдущем батче; полный новый GUI процесс для B3 повторно не запускался.

## Завершённый блок B4 — Graph event picker

База `99c5f4f`. В собственной QA-копии штатными Bridge/Execute командами подготовлен attached native Graph QA Button Damage Event: Event → Native Call, Input=7. Отдельная модель графа не создавалась.

- Через UI выбран Shared A → Graph/C# Event → QA Button Damage Event / Registered event 2. Scope автоматически выбран Arena Player Turret. **CU PASS исполнения:** при Play начальная активация дала Health=93; один клик Shared A дал 86 в native Runtime Inspector и подписи Entity. Повторного эффекта от перерисовки до Stop не наблюдалось.
- **Найден дефект:** выбранный route снова показывался как None / choose… при сохранённом и работающем native event. В buildInspector не передавался current selected item.
- Исправлен выбор current item из native DTO для Graph/C# route (с учётом placement), Native operation, UI Signal и Purchase Prefab. Native authoring, wire format, execution и clocks не менялись.
- В существующий SDK smoke добавлены четыре проверки настоящих Swing combo после native authoring refresh. Финальный standalone Release / полный SDK smoke **PASS, 274.11 s**, 1 декабря 2026, образ `5ff7ca81c51a40189b4d82f0e87d66b2`. Все четыре native DTO/Swing проверки current selection PASS; shutdown surfaces=0, fatal Platform diagnostics отсутствуют. Отдельный Computer Use retest отображения на новом образе не выполнялся: исправление квалифицировано SDK. **B4 PASS** для исправления и описанного native route; managed C# route через GUI и combined Signal сценарий отдельно не закрыты. Native C++ не менялся, повторный CTest/clang-tidy в B4 не запускался; прежний analyzer FAIL не переименован в PASS.

## Завершённый блок B5 — точный отказ покупки и partial contract

1 декабря 2026, база `e158613`. **Пункт 15: AUTO PASS точного native контракта**, в дополнение к CU-отказу без списания из B2. Product code не менялся.

- Постоянный Purchase regression различает cooldown и занятое место: сразу после успешной покупки ожидается gameplay.purchase_cooldown; после 31 native tick при достаточных средствах — gameplay.purchase_space_occupied. Прямое сравнение до/после отвергнутой операции подтверждает неизменные currency и число Entity; transient projectiles не используются как косвенный счётчик.
- Native Debug EpidemicGameUiTests build **PASS 105.36 s**, адресный CTest Write/Read **PASS 4.23 s**. Остальные пройденные CU-сценарии не повторялись.
- Changed-file clang-tidy **FAIL 12.50 s**: прежние 9 diagnostics в неизменённых scene_state.h, scene_composition.h, editor_commands.h, editor_project.h. На добавленных строках нет diagnostics; проверки не ослаблялись.
- Отдельная native IPC проверка partial UI **PASS 3.19 s**: attached Graph выполняет первый damage, breakpoint перед вторым останавливает tick. Inspector Health=93, native UI хранит committed100 с partial=true. Завершение tick даёт Health86 в обоих и partial=false. Authoring остаётся clean. GUI partial отображение ещё проверяется отдельно.
- Подготовительные partial прогоны с неверным CSV input и накопленным journal в поверхностно скопированном disposable fixture были FAIL, не PASS. Создана чистая отдельная копия и выполнен успешный прогон; правила production recovery не менялись.

## Завершённый блок B6 — визуальный partial breakpoint

1 декабря 2026, образ `5ff7ca81c51a40189b4d82f0e87d66b2`, отдельная `.ai/fiii1-partial-qa` с двумя native damage calls и сохранённым breakpoint на втором. **Пункт 16 CU PASS**, нового product code нет.

- Play/MainMenu → Start: Paused, session 1, tick 1. В native Game видна жёлтая пометка Debug partial tick / last committed UI values; HUD Health=100, Runtime Inspector points=93.
- Один Step Tick: tick 2, HUD и Inspector показывают 86, partial-пометка исчезла. Поэтому частичное состояние debugger не выдаётся за committed UI.
- Stop: entities=0; редактор закрыт. Временный breakpoint принадлежит только отдельной QA-копии, проект владельца и основной sample не менялись.

## Завершённый блок B7 — Style/override/image/new process

1 декабря 2026, тот же standalone и собственная основная QA-копия. **Пункт 22 CU PASS**, product code не менялся.

- В общий QA Shared native Style добавлен aspect.png. Button B наследует изображение; Button A с уже существующим локальным appearance override получил явный Image через UI picker. Оба рисуют настоящие PNG pixels и текст разного размера (local32/shared54, ранее подтверждённые native DTO).
- Save, полное завершение, новый GUI процесс и reopen UI/QA Remaining: обе текстуры и различие размеров текста сохранились, документ clean.
- Зафиксирована гранулярность текущей модели: local appearance override перекрывает весь appearance; новое image общего Style не обязано проходить через этот override. Поэтому комбинированная проверка использует явный Image A и inherited Image B. Per-property appearance inheritance этим PASS не заявляется.
- При настройке A на новом образе дополнительно визуально подтверждён B4: picker показывает QA Button Damage Event / Registered event 2 и правильный Player scope вместо None после reopen.

## Завершённый блок B8 — native custom Signal и modal input

1 декабря 2026, тот же standalone, отдельная `.ai/fiii1-signal-qa`. **Пункт 23 CU PASS**, product code не менялся.

- Через штатные Bridge/IPC/Execute подготовлены настоящий attached Graph Event → Send UI Signal (`qa.custom.open`) и Flow Source → Signal target. После Play без ручного выбора экрана открылся именно QA native Signal reached с собственными Input/Damage/Pause.
- Физическая клавиша добавила к Игрок символ ф, Enter подтвердил Игрокф. Следующий символ и изменил draft на Игрокфи; Escape вернул Игрокф. Обычная кириллица не объявляется IME qualification. `type_text` не изменил native Input, поэтому вставка этим инструментом не засчитана.
- Перед ручным событием Health=93 (начальная активация уже существующего damage Graph этой QA-копии). Один Damage 7 дал 86 в подписи Entity и Runtime Inspector. Modal Pause остановил native tick 3263; клик по видимой нижней Damage не изменил Health/tick. Продолжить вернул собственный экран с Игрокф и Health86, без отложенного повторного урона.
- Stop: entities=0. Managed route GUI, atlas и физические input/window/DPI проверки остаются отдельным остатком.

## Завершённый блок B9 — missing-reference diagnostic

1 декабря 2026. **Пункт 12: native deletion + CU diagnostic/repair PASS**, новый образ `47ffbe15b3044afaaf84bec25585dba3`.

- В отдельной QA-копии штатной native командой удалён UI Document, используемый Screen. Удаление через GUI отдельно не выполнялось. При reopen Flow найден дефект отображения: native ui.screen_document_missing уже присутствовал, но статус показывал только первое глобальное Warning ui.flow_dead_end.
- В GameUiDesigner ошибки native DTO теперь имеют приоритет перед предупреждениями, отображаются красным; остальные сообщения доступны в подсказке. Validator и модель ссылок не менялись.
- Постоянная SDK regression создаёт настоящий UI Document/Flow, удаляет target native командой, проверяет actual Swing status и дополнительные предупреждения; переназначает Screen и проверяет исчезновение ошибки из статуса и подсказки.
- Standalone Release / полный SDK smoke **PASS, 293.70 s**; новый regression PASS, 100 preview lifetimes, independent HWND/reopen, reconnect, shutdown surfaces=0 и отсутствие owned JCEF после завершения. Изменены только Java UI/test, native CTest и прежние analyzer diagnostics повторно не запускались.
- CU retest нового образа: красный ui.screen_document_missing виден. В Inspector выбран UI/MainMenu вместо None, ошибка исчезла, остался независимый dead-end warning. Save вернул clean state. Исходный проект владельца не менялся.

## Завершённый блок B10 — managed route CU PASS

1 декабря 2026, тот же образ B9. Владелец явно разрешил OK в Trust Script Build; запрос подтверждён через GUI. Штатный Build & Register создал новую generation, Play запустил её без last-successful fallback. Bound Text показал86; один Managed Damage14 дал72. В Runtime Inspector qa.Turret / Health=72, Range175; native editor.example.health/points=93 — отдельное поле. Перерисовка до native tick1403 не повторила событие. Stop на tick1812: entities=0. **Пункт19 CU PASS**, прежний Trust blocker снят. Text в disposable fixture обрезан из-за заданной fontSize48 при исходной высоте32, это не дефект layout.

## Блок B11 — Navigation и atlas

1 декабря 2026. Найден конфликт сохранённого SDK layout: встроенная Project со служебным container перекрыла Navigation. В standalone эта инфраструктурная панель теперь недоступна, Reset panel layout явно показывает собственные группы. SDK regression проверяет unavailable Project. Standalone Release/полный SDK smoke **PASS399.22 s**, образ `9cefd98ec9f148ba979352079bae728a`. CU нового процесса: правильный Project Explorer, Scene Tools/Inspector, служебного Project нет.

**Пункт9 CU PASS:** отдельный fixture создан через C++ ProjectFolder/CookProjectPng/SetSpriteSheet, проверено Save/Open native процессом (**PASS25.59 s**). Два UI Image на одном реальном region102 созданы через Bridge/Execute (**PASS2.93 s**); целиком новый GUI процесс загрузил PNG и region. Stretch растягивает углы, NineSlice сохраняет тонкую рамку и углы при resize800×240 до большего прямоугольника. Соседняя розовая половина atlas не попала ни в один Image. Save clean. Production renderer/model не менялись, новый публичный IPC не добавлен.

Подготовительные helper FAIL (MSBuild XML namespace и запрещённые пробелы в region name) исправлены в disposable helper; production validator не ослаблялся. Эти FAIL не считаются qualification PASS.

## Завершённый блок B12 — отдельное окно и контекст

Через штатное меню вкладки Open Tab in New Window физически открыто независимое окно UI с PNG/NineSlice. Найден и исправлен дефект: после main Graph → floating UI Palette/Inspector оставались Graph. Теперь активный DocumentView учитывает выбор SDK FileEditor, focus его компонентов и активацию floating Window; UI tools берутся у этого экземпляра редактора, глобальный focus listener освобождается с PlatformSession, закрытие view очищает ссылку. Runtime clock/model и IPC не менялись.

**CU retest PASS** на образе `7b31adc0e25744bda4cd8d2797fdffe0` с этим production fix: main Graph → floating Canvas возвращает UI tools; main QA Window Flow показывает Screen Inspector, возврат к floating Canvas показывает Image / Region NineSlice с сохранёнными width1323.0024/height346.9249; закрытие floating возвращает Flow Inspector. Foreground Graph не перекрывается native viewport. Atlas resize сохранён и прочитан новым процессом. Настройка/доработка SDK regression не меняла этот production fix; полного PASS20/24 из-за оставшихся физических подчастей нет.

Проверены два подключённых монитора1920×1080, второй справа. Перенос окна к границе показал обрезание Computer Use capture по основному экрану; полностью наблюдаемое окно возвращено обратно. Запуск SystemSettings.exe для DPI закончился timeout/отсутствием targetable Settings; helper восстановлен. Масштаб Windows не менялся. Mixed DPI/полный второй монитор, Escape во время удерживаемого drag и gameplay held-key blur не объявлены PASS.

Настроенные preload профили Windows: US00000409 и RU00000419. Composition IME профиль в этой конфигурации не подтверждён; проверка NOT RUN. Ничего не устанавливалось и языковые настройки не менялись.

Финальная standalone Release упаковка/полный SDK smoke **PASS319.30 s**, образ `c4b2228854f144009cdfb4cb998ebc14`. Registered floating WindowListener regression восстанавливает собственные Palette/Inspector после main Game; сохранены missing-reference regression, 100 preview lifetimes, independent HWND/close/reopen, reconnect, shutdown surfaces=0, no fatal Platform diagnostics и отсутствие owned JCEF после завершения. Изменены только Java UI/test и документация; нового native кода в продукте нет. Два Java deprecation diagnostics относятся к прежним HttpConfigurable и Disposer.isDisposed, новые строки diagnostics не добавили. Native CTest и исторический clang-tidy backlog не запускались повторно и не переименованы в PASS.

После завершения удалены пять промежуточных QA-образов этого блока: `9cefd98ec9f148ba979352079bae728a`, `dadd7e9274364848b37b2978928e03a5`, `7b31adc0e25744bda4cd8d2797fdffe0`, `a6ab9c8a123e409597a56911da31da7a`, `d1ff96374f6e4d02a5baf13688a353aa`. Подтверждено отсутствие всех пяти каталогов и наличие финального `c4b2228854f144009cdfb4cb998ebc14/EpidemicEditor/EpidemicEditor.exe`. QA-проекты для оставшихся ручных проверок сохранены.

Подготовительные SDK прогоны были **FAIL**, не qualification PASS: timeout активации247.19/237.90 s, неподходящий межконтейнерный setCurrentWindow254.85 s, отложенная проверка исходного контекста248.43 s. Исправлен тест: openFile с конкретным основным EditorWindow, проверка Game в том же EDT-действии, вызов зарегистрированного WindowListener, проверка владельца обоих tools и восстановление двух UI surfaces перед прежним lifecycle сценарием. Физический переход отдельно подтверждён CU; кодовые criteria не ослаблялись.

## Проверки кода

- Standalone Release / полный SDK smoke: **PASS, 291.13 s**, образ `8b25f28a5c77487bb3816bb25490185f`. Включает регрессии focused invalid Save/Escape, inherited native Font/Image, верхние Play/Stop во время Loading; GPU pixels, Fit и Flow no-dirty. Также 100 UI preview lifetimes, independent HWND/reopen, reconnect, shutdown surfaces=0 и отсутствие owned CEF после завершения.
- После семантического ревью устранён повторный parse preview внутри asset filter. Финальная упаковка/полный SDK smoke этой версии: **PASS, 305.52 s**, образ `1fa41966a60d4d1abc320844c071cffc`; все адресные регрессии и shutdown/lifetime checks прошли.
- Native Debug EpidemicGameUiTests: сборка **PASS, 150.72 s**, CTest **2/2 PASS, 5.59 s**. Включены GraphSignalRoundtrip, bounded OnEnter cycle, invalid ButtonClick reference, Tab/Shift+Tab, Slider/input, modal/committed tick, Pause/Step, purchase/insufficient funds/duplicate cooldown, Stop authoring isolation, Save/read другим процессом. Полный CTest не запускался.
- Адресная native projection проверка отдельного процесса: **PASS, 2.84 s** (финальное расширение). Сохранённые общий fontSize=54 и локальный override=32 читаются из native preview; изменение foreground реального source Progress Bar в UI/HealthBar распространяется в HUD и Pause; Undo восстанавливает цвет; Save/Open ещё одним backend процессом сохраняет распространение цвета и собственные points/maximum bindings экземпляра HUD. Native frame сохраняет opacity=0.5/0; визуальная проверка самого opacity отдельно не пройдена. String → Two-way Slider отклоняется с ui.binding_type без изменения revision.
- Адресная managed UI integration на отдельном временном проекте: **PASS, 15.93 s**. Offline SDK build/export schema/register/attach, реальный native Event Graph вызывает C# ApplyDamage: Health 100→86; native UI Text и Runtime Inspector согласованы. Это проверка managed runtime поля, а не authoring default. GUI route picker этим не квалифицирован.
- Managed architecture + negative self-test: **PASS**, 2 production projects. Ранее пройденный architecture freeze self-test не выдаётся за повторный запуск в этом батче.
- Changed-file analysis: **FAIL**, не подавлен. Актуальная clangd database подготовлена; выбран изменённый game_ui_tests.cpp. Все 9 итоговых diagnostics расположены в неизменённых scene_state.h (signed bitwise), scene_composition.h (exception/noexcept), editor_commands.h и editor_project.h (exception escape). На добавленных строках теста diagnostics нет. Pipeline, allowlists и warnings-as-errors не изменены.
- Ошибочные подготовительные прогоны не являются PASS: отсутствовавший фокус Inspector в первом SDK тесте; неактивированный Event нового Graph fixture; выбор Canvas вместо reusable source-widget и неверная интерпретация source_document в диагностическом helper; отсутствующий каталог architecture self-test. Исправлена подготовка, затем выполнены успешные прогоны выше.

## Исходный Computer Use батч — до B1–B12

Использован [computer-use](C:/Users/Akku/.codex/plugins/cache/openai-bundled/computer-use/26.1120.50957/skills/computer-use/SKILL.md). CU выполнялся на образе `8b25f28a5c77487bb3816bb25490185f`. Проверялась собственная копия `.ai/fiii1-remaining-qa/Project.epidemicproj`; исходный проект владельца не менялся. Между UI-батчами управление прекращалось. Основной прогон — в развёрнутом окне 1920×1032.

- **3 CU PASS:** modal false→true, смена документа Screen, Save/close/reopen сохраняют оба свойства. Use for Play запускает именно QA Controls; modal screen стоит на native tick 0. Прежние authoring/selection/drag/Undo не повторялись.
- **9 CU PASS по подчастям:** Noto Sans/кириллица, Left/Center/Right, Wrap/Clip/Ellipsis, изменение fontSize; Contain даёт поля и круг, Fill обрезает края с сохранением круга, Stretch растягивает круг; half-alpha PNG смешивается с фоном. Node opacity дополнительно CU PASS в блоке B1; Nine Slice/Region остаются NOT RUN.
- **10/22 CU PASS по подчастям:** общий Style изменил оба Button, затем local fontSize первого=32 и новый shared fontSize=54 изменили только второй. Save завершился; значения 32/54 подтверждены новым backend процессом. Inherited NotoSans виден в picker. Reusable распространение проверено отдельно native projection, не объявлено полным CU workflow.
- **11 CU PASS по подчастям:** invalid width блокирует Save; Cancel сохраняет вкладку/draft. Discard Document откатил перемещение только проверяемого UI Document; reopen вернул исходное положение. Другая попытка закрытия → Save All сохранила и закрыла вкладку. Focused Escape после исправления проверен реальным Swing SDK regression. Два одновременно dirty UI Document дополнительно CU PASS в блоке B1.
- **18 CU PASS по подчастям:** Slider drag за пределы clamp, release без залипания capture; Left меняет по step=5. Scroll View 160 с дочерним Text 500 прокручивается и обрезает содержимое; Shift+Tab возвращает предыдущую кнопку. Ранее принятые Input/Checkbox/Dropdown не повторялись. Реальный IME и удержание WASD при смене окна NOT RUN.
- Верхние Play/Stop после фокуса native Slider: новая native session → Stop, entities=0, **CU PASS**. Ранее исправленная внутренняя Stop уже проходила retest.
- Новый запуск сохранил Style, PNG и UI документы. После нового Play Slider/Scroll вернулись к исходным runtime значениям. Полный MainMenu→HUD→Pause→Resume→Stop новым процессом дополнительно CU PASS в B2.
- **20/24:** SDK owned HWND lifecycle PASS. Физический вынос через CU не завершён: API drag отвергает endpoint за границей окна. Escape во время удерживаемого физического drag этим API не выполнен. Это NOT RUN, не доказанный дефект docking. DPI 100/150%, контролируемый второй монитор и реальный IME NOT RUN.

## Что ещё не принято

Владелец принял1,2,4,5,7,8; дефект6 исправлен и CU PASS. Atlas9, managed route19, custom Signal23, missing reference12, Style/reusable и dirty isolation завершены; повтор не требуется. Остались четыре физические подчасти исходных18/20/24: настоящий IME, удержанный gameplay input при blur, Escape до отпускания Flow drag, mixed DPI/полное отображение второго монитора. Точные действия и ограничения — в [FIII1_MANUAL_QA](FIII1_MANUAL_QA.md). Они не объявлены PASS.

Обнаруженные продуктовые дефекты этого батча исправлены и имеют регрессии. Оставшаяся квалификация и analyzer backlog явно отделены от кода. F-III.1 не заморожен, следующий этап не начат.

## Руководство и сборка

В Vault сохранено [руководство редактора](<../../Documentation/Epidemic Engine Vault/13 Руководство редактора/00 Начало работы.md>): 17 страниц с покрытием 47 зарегистрированных панелей. Уточнены effective assets, отмена draft и выбор source-widget reusable.

Текущий проверенный EXE после финального ревью:

```powershell
& 'D:\MyProjects\Epidemic engine v2.0\Temp\U\verification-images\c4b2228854f144009cdfb4cb998ebc14\EpidemicEditor\EpidemicEditor.exe'
```

Push не выполняется.
