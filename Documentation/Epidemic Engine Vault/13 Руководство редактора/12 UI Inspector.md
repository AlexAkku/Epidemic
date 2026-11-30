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

Импортируйте TTF/OTF или изображение в Content, затем выберите в picker. Clear снимает явное назначение. Если ресурс наследуется от Style, effective значение может остаться — это не обязательно ошибка очистки.

Contain вписывает с пропорциями, Fill заполняет с обрезкой, Stretch растягивает. Region выбирает область атласа, Nine Slice требует подходящего ресурса/границ. Tint меняет цвет, opacity — прозрачность. Для кириллицы нужны glyphs в шрифте, не только его название в поле.

## Styles

Create Style создаёт общий стиль, назначаемый нескольким виджетам. Edit shared style меняет общие поддержанные свойства. Явное поле элемента — override, способный перекрыть стиль. Сравнивайте локальное и effective значение; Save сохраняет ссылку, а не только видимый результат.

## Bindings и actions

Binding связывает UI с native runtime полем Entity/component. Text/Progress показывают live-значение; Two-way запись разрешена лишь для совместимого типа/поля. Mock может отличаться от Live.

OnClick/OnChange выбирает action, затем target: экран/overlay, Graph/C# event или gameplay действие. Нужны реальные зарегистрированные route/scope, а для managed типа — успешный Build & Register. Java не исполняет C#.

Input использует Backspace, Enter commit и Escape cancel; Checkbox/Dropdown — клавиатурный фокус. Slider ограничен minimum/maximum/step. Scroll View требует содержимого больше viewport. Отображение кириллицы не доказывает работу реального IME.
