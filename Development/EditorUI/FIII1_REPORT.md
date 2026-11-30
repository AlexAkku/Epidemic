# F-III.1 — текущий отчёт

30 ноября 2026. Отправная точка текущего батча: `2b50266`. **F-III.1-GATE: AWAITING MANUAL ACCEPTANCE. F-III.2 не начат.** Непройденные проверки не переводятся в PASS по наличию кода.

## Реализация текущего батча

- Назначенная текстура рисуется у подходящих controls, в том числе Button, между фоном и границей/текстом. Ранее presenter рисовал image только у Kind::Image.
- Завершённые UI resources загружаются в GPU через GameUiPresenter::Pump **до Renderer::Begin**, как и ресурсы Scene. Ранее CreateTexture вызывался при recording и отказывал с `Invalid external BGRA texture`; это объясняет длительное Image loading/unavailable. Presenter показывает конкретную ошибку ресурса вместо общей надписи. Foreground tint сохраняется.
- Game Fit использует Scrollable host, который отслеживает viewport extent. Убран preferred size 0×0 и revalidate-loop из sizeGame.
- Flow click без движения не посылает screen-set; hit-test идёт от верхнего нарисованного экрана. Сброс drag delta, Snap, selected outline и Escape cancellation находятся в том же gesture-контексте.
- Java Enter нормализуется в native key 13, Delete — 46; pressed/released используют один код.
- Runtime command gate допускает transient Loading после focus-loss input-reset/blur, сохраняя project/generation/connection и capability checks. Проверка capability берётся непосредственно из актуального native reply, без вторичного требования Ready.
- Добавлены регрессии: реальный GPU pixel назначенного Button image с учётом native tint, Flow selection без revision mutation, Fit native extent и production Runtime Stop при transient Loading. Первый прогон выявил запрет GPU upload внутри кадра; последующее сравнение пикселей скорректировано на предусмотренный foreground tint. Эти неуспешные прогоны не являются PASS.

Изменения не вводят Java gameplay loop и не меняют native scheduler. Принятый контракт независимых Graph activation сохраняется: последовательное получение урона само по себе не означает недетерминизм. Атомарный AoE требует одной native операции/транзакции над набором целей. См. [FIII_DATA_ADR](FIII_DATA_ADR.md).

## Проверки

- Native Release EpidemicUiViewport: **PASS**, финальная сборка 93.47 s.
- Architecture freeze self-test: **PASS**, native/script/managed routing принят, forbidden fixtures отвергнуты.
- Финальный standalone Release / полный SDK smoke: **PASS, 284.24 s**. Новые GPU/Flow/Fit/Loading-Stop регрессии прошли; 100 UI preview lifetimes, independent HWND/reopen, reconnect, shutdown surfaces=0 и отсутствие owned launcher/CEF после завершения — PASS. Две прежние Java deprecation/removal warnings сохранены.
- Changed-file analysis: **FAIL**, не подавлен. Общая database не содержала standalone adapter; подготовлена актуальная host-specific база `build/ui-host-clangd`. Dependency scan и header consumer прошли. Два TU получают диагностики в неизменённых `scene_state.h` (signed bitwise), `renderer.h` (narrowing), `scene_composition.h` (noexcept), а также старых участках `native_viewport.cpp` (float loops и прочие существующие warnings). Это backlog, а не PASS анализаторов. Pipeline/allowlists/checks не изменялись.
- Документация: **PASS** механической проверки 17 страниц, внутренних wikilinks и покрытия всех 47 зарегистрированных панелей.
- Полный CTest в этом батче не запускался. Native gameplay/core не менялись; SDK smoke и native viewport build квалифицируются отдельно от CTest.

## Computer Use: точечный прогон

Использован навык [computer-use](C:/Users/Akku/.codex/plugins/cache/openai-bundled/computer-use/26.1120.50957/skills/computer-use/SKILL.md). Проверялась только собственная копия `.ai/manual-qa-20261130/Project.epidemicproj`, не исходный проект владельца. Между UI-прогонами Computer Use прекращался; код и тесты менялись обычными инструментами.

На образе `7b2d1dd6882c4fc59d1878a8eaaa5622` реально подтверждено:

- Назначенная Turret.png видна на Start Button в native Game.
- Fit viewport показывает меню и после скрытия/возврата Tool Windows занимает доступную область.
- Input: `Игрок` → `Игрокф` → Enter → `Игрокфи` → Escape возвращает **Игрокф**. Enter commit исправлен.
- Flow revision 13 остаётся 13 при клике на HUD, без dirty.
- Drag из перекрытия GameOver/QA Screen перемещает верхний QA Screen, revision 14; Undo возвращает позицию и revision 13.
- Внутренняя Stop ещё отказала: обнаружено вторичное Ready-требование в supports; исправлено после этого прогона. Верхняя Stop завершила session, runtime entities=0. Этот отказ исправлен в финальном образе; результаты retest ниже.

На финальном образе `7e85356fa5d249b49a99c27e661d2db8` дополнительно **CU PASS**: внутренняя Stop после фокуса Input завершает Session 1; повторный Play → HUD показывает загруженное изображение вместо Image loading; внутренняя Stop во время Running завершает Session 2 на Tick 403, entities=0. Окно закрыто штатно.

Escape посередине физического Flow drag и авторские значения после Stop отдельно не сравнивались. DPI/второй монитор/реальный IME остаются NOT RUN.

## Ручная приёмка и остаток

По текущей нумерации владелец принял **1, 2, 4, 5, 7, 8**. У пункта 6 устранён и визуально подтверждён заявленный дефект текстуры; это не заменяет весь дополнительный style/atlas workflow пункта 9.

Пункт 3 частично проверен: Add Screen/Signal authoring, Save/reopen, Inspector selection, исправленные click/drag/Undo. Изменение modal/document и Use for Play специально не перепроверялись. 9–18 имеют частичные результаты предыдущего прогона: основной MainMenu/HUD/Pause/GameOver/Restart, Damage/Money, покупка/отказ при нехватке средств, modal blocking, Step Tick, Checkbox/Dropdown. Не заявлены полные PASS для cooldown/blocked-space, shared style/reusable propagation, close dialogs, invalid references/OnEnter cycle, gameplay signal/managed binding, независимого UI окна и нового процесса с полным повтором маршрута. Подробные действия: [FIII1_MANUAL_QA](FIII1_MANUAL_QA.md).

Добавлены **22–24**, три новых сочетания функций: Style/override/new process; Signal/new screen/modal input; Flow gesture/Undo/independent window. Пока NOT RUN. Принятые владельцем сценарии повторять не требуется.

## Пользовательское руководство

В Vault создана папка [13 Руководство редактора](<../../Documentation/Epidemic Engine Vault/13 Руководство редактора/00 Начало работы.md>): 17 страниц по панелям, функциям, практическим действиям и ограничениям. Все 47 панелей перечислены; gallery/planned панели отделены от реально подключённых функций. Главная Vault ссылается на новый раздел.

## Текущий образ

Standalone Release с финальным smoke и retest:

```powershell
& 'D:\MyProjects\Epidemic engine v2.0\Temp\U\verification-images\7e85356fa5d249b49a99c27e661d2db8\EpidemicEditor\EpidemicEditor.exe'
```

Предыдущие verification-images не содержат последний runtime gate fix. Push не выполняется.
