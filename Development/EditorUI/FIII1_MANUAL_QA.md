# F-III.1 — оставшиеся проверки

1 декабря 2026. **F-III.1-GATE: AWAITING MANUAL ACCEPTANCE. F-III.2 не начат.** Результаты кода, AUTO и Computer Use разделены в [отчёте](FIII1_REPORT.md).

Остались подчасти **4 исходных пунктов: 9, 18, 20, 24**. Часть зависит от физических возможностей ввода/мониторов. Пункт19 завершён: разрешённое владельцем Trust подтверждено, штатная сборка и click effect CU PASS (B10).

Принятые владельцем **1, 2, 4, 5, 7, 8** не повторять. Дефект **6** исправлен и CU PASS. Действия ниже относятся только к оставшимся подчастям; исходные номера сохранены в справочнике после активного списка.

| Пункты | Подтверждено | Остаток |
| --- | --- | --- |
| 3 | CU PASS: authoring, selection/drag/Undo, modal/document, Save/reopen, Use for Play | Нет отдельного остатка базового сценария; комбинация 24 отдельно |
| 9 | CU PASS: кириллица/align/overflow/fontSize, Contain/Fill/Stretch, alpha PNG | Opacity CU PASS (B1); остаток: Region/Nine Slice с атласом |
| 10, 22 | CU: общий Style, local override, shared mutation; AUTO: другой процесс 32/54, reusable HUD/Pause + Undo/Save/Open с HUD bindings | Reusable CU PASS (B3), полный Style/override/image/new process CU PASS (B7); остатка нет |
| 11 | CU: invalid Save/Cancel/Discard/Save-close; SDK: focused Escape/error border | Нет: изоляция двух dirty документов + новый процесс CU PASS (B1) |
| 12 | AUTO: bounded OnEnter cycle и invalid ButtonClick reference; native deletion + SDK/CU missing-reference diagnostic/repair PASS (B9) | Нет; удаление подготовлено native командой, GUI repair пройден |
| 13–17 | Базовый маршрут пройден ранее; AUTO: native Event/tick/modal/Step/authoring isolation, purchase/insufficient/cooldown | HUD/Inspector и session reset CU PASS (B2); Точный blocked-space/no-charge/no-spawn AUTO PASS (B5), partial publication AUTO PASS; visual partial breakpoint/Step Tick CU PASS (B6), остатка этих подчастей нет |
| 18 | CU: Input/Checkbox/Dropdown, Shift+Tab, Slider clamp/release/step, Scroll clipping | Реальный IME; удержание gameplay input при смене окна |
| 19, 23 | AUTO: native Signal и managed binding; CU: native route B4, combined Signal B8, managed route/scope/Save/штатный Build & Register/click86→72 и Inspector72/Stop B10 | Нет |
| 20, 24 | SDK: independent HWND/reopen/lifecycle; CU: Flow selection/drag/Undo | Физический вынос/переключение документа и Escape во время удерживаемого drag; DPI/монитор |
| 21 | Новый процесс сохранил UI/Style/PNG, runtime controls reset | Нет: полный маршрут новым процессом + session reset CU PASS (B2) |

## Сборка и копия

```powershell
& 'D:\MyProjects\Epidemic engine v2.0\Temp\U\verification-images\47ffbe15b3044afaaf84bec25585dba3\EpidemicEditor\EpidemicEditor.exe'
```

Standalone Release / полный SDK smoke PASS, 293.70 s (B9). Скопируйте целиком `Samples/FIII_2D_Production_Demo`, включая `.epidemic`, в отдельную папку, откройте её `Project.epidemicproj`, разверните окно. Для runtime выберите штатный `UI/GameFlow` → Use for Play → Save. Собственные QA Flow могли назначать другой entry. Эталон не редактировать.

## Активный остаток — не повторять уже пройденные части

1. **9: атлас.** Opacity 1/0.5/0, Undo и сохранение новым процессом уже CU PASS (B1), не повторять. Для Region/Nine Slice выберите реальный atlas region с подходящими границами, измените размер Image: углы сохраняют форму, центр растягивается. При отсутствии такого fixture честно отметьте NOT RUN.
2. **18/20/24: физический input/window.** В Game удерживайте WASD, переключитесь на другое окно и отпустите там; возврат не оставляет движение/кнопку зажатыми. Для IME используйте установленный метод с composition/commit/cancel; обычная кириллица его не заменяет. Вынесите UI Document/Flow в отдельное окно, переключите UI/Graph/Game: Palette/Inspector следуют активному документу, чужого viewport поверх окон нет. На Flow начните drag Screen и нажмите Escape до отпускания мыши: координаты/revision не меняются. Закройте отделённое окно, reopen. DPI 100/150% и другой монитор проверять только при реальной возможности, иначе NOT RUN. API Computer Use не позволяет выполнить endpoint вне текущего окна или клавишу во время удержания drag, поэтому эти действия пока не квалифицированы физически.

Сообщите номера подчастей и PASS/NOT RUN либо действие и фактический результат. Ни одна непроверенная среда не превращается в PASS по успешному SDK smoke.

## Справочник исходной нумерации

Ниже сохранены исходные действия для сопоставления прежних ответов. Это **не** активный повторный полный прогон; актуален только остаток выше.

## Проверка исправлений

1. **Первое открытие нового UI Document.** Сразу после запуска создайте UI Document через Explorer → New Document, до открытия Main Menu. UI Palette должна наполниться без переключения вкладок/перезапуска. Add Widget, double-click и drag/drop добавляют виджеты в новый документ. Откройте Main Menu: чужих добавлений там нет. Повторите на втором новом документе.
2. **Категории Palette.** Дважды щёлкните Layout, Display, Controls и Reusable, в том числе после выбора Button и Reusable Widget. Категория только раскрывается/сворачивается: число виджетов, dirty и revision не меняются. Add Widget на категории отключена, перетаскивание категории не создаёт элемент. Двойной клик и drag/drop по листовому элементу создают именно его тип.
3. **UI Flow и его Palette.** Откройте UI/GameFlow. В Palette должны быть Add Screen и Add Transition, без дерева виджетов UI Document. Создайте отдельный UI Document с Button; Add Screen в Flow ссылается на него. Для Transition выберите source/target/event; ButtonClick требует Widget из source document. Для Signal задайте уникальное имя. Выбор экрана на Canvas показывает его документ и modal в Inspector; там нет добавления новых виджетов. Измените modal/document, позицию экрана, Save и reopen: настройки сохраняются. Use for Play задаёт используемый Flow; верните штатный GameFlow перед runtime-проверками.
4. **Боковые деревья.** Scene Hierarchy и UI Hierarchy — отдельные кнопки слева рядом с Navigation, изначально свёрнуты. Scene Hierarchy выбирает Entity сцены, UI Hierarchy — Widget активного UI Document. ПКМ-команды относятся к правильному дереву. Сворачивание дерева не закрывает Canvas. Переключение Scene/Graph/UI не оставляет старую Palette.
5. **Типы Inspector и категории.** Сравните Canvas, Text, Image, Button, Slider, Dropdown, Input и Grid Layout. У Canvas нет Font/текста/действий кнопки; у Text есть текст и Font; у Image — Image/fit; у Button — текст и Action; у Slider — bounds/step; у Dropdown — options; у Input — placeholder/maxLength; у Grid — columns/spacing. Сверните Layout, переключите другой виджет и вернитесь: состояние категории данного типа сохраняется. Прокрутка должна быть заметно быстрее, поля не обрезаются по ширине панели.
6. **Font и Image без сброса.** Выберите Button. В Assets назначьте Noto Sans, затем Image. После каждого выбора и повторного выбора Button список показывает назначенный ресурс, а не Choose. Измените fontSize/text/background: назначения остаются. Save/reopen сохраняет их. Clear Font/Image снимает явное назначение; если ресурс наследуется от общего Style, эффективный ресурс может оставаться виден. При удалённом ресурсе нужна диагностика, а не фиктивное успешное отображение.
7. **Scene/Prefab контексты.** Откройте Scene: Prefab Editor не должен автоматически появляться. В Scene Tools выберите Entity через Scene Hierarchy, измените доступное native поле, Enter, Undo/Redo и Save. Откройте Prefab: появляется Prefab Editor с полями его компонентов. Проверьте одну scalar правку, Revert instance override, Attach/Remove Component и Sprite на отдельной копии. Components/Resources и группы полей сворачиваются, пустые категории действий скрываются. Во время Play авторские изменения заблокированы. У корня Scene нет вымышленных scalar-параметров: для полей выберите Entity.
8. **Code Properties.** Откройте `.cs` в Code Space и вкладку Code Properties. Должны отображаться имя/путь/UTF-8, длина, Saved/Modified, состояние сборки и число зарегистрированных типов проекта. Переключите два `.cs`, измените текст: данные следуют активному исходнику. Это read-only metadata; свойства компонентов меняются в Prefab/Scene Inspector. LSP symbol properties и автоматическое редактирование деклараций из Code Properties явно не реализованы и остаются backlog.

## Ещё не принятый функционал UI

9. **Внешний вид.** На Text назначьте Noto Sans, кириллицу и длинную строку. Сравните Left/Center/Right, Wrap/Clip/Ellipsis и fontSize. На Image проверьте Contain/Fill/Stretch, opacity и фон. Для Nine Slice/Region используйте существующий атлас с регионами, если он есть; отсутствие тестового атласа отметить отдельно NOT RUN. PNG не предлагается как Font.
10. **Общий Style и reusable.** Создайте Style кнопкой Create Style, назначьте двум Text/Button. Через Edit shared style измените общий fontSize/background/font: оба элемента должны измениться. Явное поле одного элемента остаётся его override. В UI/HUD и UI/Pause найдите Reusable HealthBar, измените исходный UI/HealthBar, проверьте оба экземпляра с их собственными bindings. Undo/Save/reopen сохраняют корректные ссылки.
11. **Невалидный draft и закрытие.** В width введите `invalid`, Save должен отказать и оставить dirty. Escape отменяет draft; валидная правка сохраняется. На трёх попытках закрытия изменённого документа проверьте Cancel, Discard и Save. Cancel сохраняет вкладку/draft, Discard откатывает только этот документ, Save сохраняет и закрывает. Второй изменённый документ не теряется.
12. **Flow validation.** На отдельной копии Flow добавьте Screen без входящих переходов — ожидается диагностика недостижимости. Для проверки ссылки попробуйте удалить из Explorer UI Document, на который ссылается этот Screen: операция должна либо отказать с reason, либо оставить явную missing-reference диагностику. Для цикла добавьте два Screen A/B с переходами OnEnter A→B и OnEnter B→A; задайте A как Entry и Use for Play. Запуск должен дать bounded diagnostic, без бесконечного переключения/зависания. Undo/Restore верните документ и штатный GameFlow → Use for Play → Save. Не выполнять на единственной рабочей копии demo.
13. **Main Menu → HUD.** Play → Game: главное меню видно в native viewport, gameplay tick стоит. Нажмите «Начать»: открывается HUD, запускается C++ Runtime; WASD двигает игрока. Mock Preview в UI Designer не подменяет Game. Health/Money/Wave читаются из runtime.
14. **Damage/Money.** Нажмите «Получить урон · 7» и «Получить 25» по одному разу. HUD и Runtime Inspector показывают соответствующие изменения после native tick. Перерисовка/переключение окон не повторяет эффект. Разные независимые Entity могут получать свои эффекты в разные тики — принятый контракт, не новый FAIL.
15. **Покупка.** При Money≥25 и свободном месте «Купить турель · 25» создаёт Entity и списывает 25. Если место занято, отойдите WASD. Отдельно проверьте отказ при недостатке средств/занятом месте/cooldown: без фиктивного списания и создания. Двойной клик не обходит cooldown.
16. **Pause и committed UI.** Пауза открывает overlay, gameplay tick и Wait стоят. HUD под модальным overlay не реагирует. Runtime Step продвигает один native tick; Resume/Back возвращает игру. При breakpoint посередине тика debugger может показывать частичное состояние, а UI — последнюю committed публикацию с пометкой partial. Отключите breakpoint после проверки.
17. **Game Over/Restart/Stop.** Доведите Health игрока до нуля: Game Over. Restart создаёт новую session с исходными значениями. Stop не переносит runtime Health/Money в авторские Prefab или UI Document.
18. **Ввод и контролы.** В Main Menu проверьте кириллицу, Backspace, Enter commit, Escape cancel, Tab/Shift+Tab, Checkbox и Dropdown с клавиатуры. Для Slider добавьте отдельный экран: minimum=0, maximum=100, step=5, value=25. В Game потяните за пределы виджета, отпустите: значение ограничено, capture не залипает; стрелки меняют его по шагу. Для Scroll View задайте высоту 160 и дочерний Text высотой 500: wheel прокручивает содержимое, clip действует; переключение окна не оставляет зажатых кнопок. IME при отсутствии метода ввода отметить NOT RUN.
19. **Gameplay binding/events.** На отдельной кнопке выберите Action → Graph/C# Event, затем реальный зарегистрированный route и Live Entity scope. Для UI Signal сначала создайте именованный Signal transition в Flow; в Graph Gameplay/UI → Send UI Signal выберите то же имя. Исполнение native Graph должно вызвать переход. Для managed binding используйте реально прикреплённый компонент после успешного Build & Register; Text должен читать его runtime поле, а не authoring default. Неверный тип Two-way binding должен отказать, не портя native поле.
20. **Независимое окно и DPI.** Вынесите UI Document в отдельное Windows-окно, переключите Canvas/Game/Graph, закройте и переоткройте. Palette/Inspector следуют активному документу, viewport не перекрывает чужое окно и освобождается при закрытии. При возможности второй монитор и DPI 100/150%; физически непроверенные условия отметить NOT RUN.
21. **Новый процесс.** Save All, штатное завершение, повторный запуск и открытие копии. UI hierarchy, assets, Style, Flow и bindings сохранены. Повторите Main Menu → HUD → Pause → Resume → Stop. Новая игра не наследует runtime значения предыдущего процесса.

## Три дополнительных сквозных сценария

Это сочетания функций. Выполненные подчасти и оставшийся end-to-end маршрут перечислены в таблице и активном остатке выше; общего PASS пока нет.

22. **Общий Style → локальный override → новый процесс.** В отдельном UI Document добавьте два Button, назначьте им один Style. Измените общий fontSize/background: оба должны обновиться. Одному задайте явный fontSize; снова измените общий — локальное поле первого сохраняется, второй наследует новое. Назначьте изображение, Save All, завершите редактор и откройте копию новым процессом. Ожидаются прежние ссылки/override и реально видимая текстура, а не только имя в picker.
23. **Собственный экран → Signal → modal input.** Создайте UI Document с Button/Input и Screen в копии Flow. Создайте Signal transition с уникальным именем и отправьте его из реально исполняемого native Graph через Send UI Signal. Use for Play, Save, Play. Должен открыться именно новый экран. В Input введите текст, Enter, добавьте символ и Escape: остаётся подтверждённый текст. Откройте modal Pause — нижняя кнопка не должна менять runtime-поле. Resume возвращает тот же экран без повторного эффекта.
24. **Flow selection/drag → Undo → отдельное окно.** Запишите revision сохранённого Flow. Обычный выбор Screen не должен делать документ dirty. Создайте перекрытие двух экранов: drag за видимую верхнюю карточку перемещает её. Undo возвращает координаты; следующий drag с Escape не публикует перемещение. Вынесите Flow/UI Document в отдельное окно, переключите активный документ — Palette/Inspector следуют ему. Save/reopen сохраняет подтверждённые координаты, закрытие окна не оставляет чужой viewport поверх редактора.

Сообщите результаты по нумерации: PASS, NOT RUN либо номер/действие/фактический результат. Пункты не считать выполненными только по наличию кнопок; текущий автоматический smoke и ручная приёмка отражаются отдельно.
