# UI Inspector

Поля соответствуют выбранному Widget kind. Canvas не должен показывать OnClick Button; категории сворачиваются с сохранением состояния для типа. Native данные остаются авторитетными.

## Категории

- Layout / anchors: размер, позиция, anchors, pivot и смещения.
- Text/font: строка, fontSize, выравнивание, Wrap/Clip/Ellipsis.
- Assets: импортированные Font/Image и поддержанные свойства изображения.
- Controls/value: minimum/maximum/step/value и свойства подходящего контрола.
- Actions: смысл OnClick/OnChange и соответствующие targets.
- Templates/reusable: ссылка на переиспользуемый UI Document.

## Ресурсы

Импортируйте TTF/OTF или изображение в Content, затем выберите в picker. Clear снимает явное назначение. Если ресурс наследуется от Style, picker показывает effective ресурс из native preview; после Clear он может остаться — это ожидаемое наследование.

В scalar-полях Enter подтверждает правку. Невалидное значение блокирует Save; Escape возвращает сохранённое native значение и убирает ошибочную рамку, сохраняя фокус поля.

Contain вписывает с пропорциями, Fill заполняет с обрезкой, Stretch растягивает. Region выбирает область атласа, Nine Slice требует подходящего ресурса/границ. Tint меняет цвет, opacity — прозрачность. Для кириллицы нужны glyphs в шрифте, не только его название в поле.

## Styles

Create Style создаёт общий стиль, назначаемый нескольким виджетам. Edit shared style меняет общие поддержанные свойства. Локальная правка appearance включает override всего appearance; это не маска отдельных полей. Поэтому изменение другого поля общего Style может не пройти в такой элемент. Image можно назначить явно через Assets, сохранив локальный размер шрифта. Сравнивайте локальное и effective значение; Save сохраняет ссылку, а не только видимый результат.

Для reusable редактируйте source-widget, на который ссылается экземпляр, а не просто корневой Canvas документа. Например, HUD/Pause ссылаются на Progress Bar `HealthBar` внутри `UI/HealthBar`. Локальные overrides и bindings экземпляра могут отличаться от источника. В стандартном UI Starter HUD использует points/maximum, а экземпляр Maximum Health в Pause — maximum/maximum. Поэтому полоса Pause остаётся полной при уроне игроку: она показывает максимальное, а не текущее здоровье.

## Bindings и actions

Binding связывает UI с native runtime полем Entity/component. Text/Progress показывают live-значение; Two-way запись разрешена лишь для совместимого типа/поля. Mock может отличаться от Live.

OnClick/OnChange выбирает action, затем target: экран/overlay, Graph/C# event или gameplay действие. Нужны реальные зарегистрированные route/scope, а для managed типа — успешный Build & Register. Выбранные Graph/C# route, Native operation, UI Signal и Purchase Prefab отображаются из сохранённых native настроек. У Graph route учитывается и Entity scope: одинаковый event ID у другого placement не означает ту же цель. Java не исполняет C#.

Input использует Backspace, Enter commit и Escape cancel; Checkbox/Dropdown — клавиатурный фокус. Slider ограничен minimum/maximum/step. Scroll View требует содержимого больше viewport. Отображение кириллицы не доказывает работу реального IME.
