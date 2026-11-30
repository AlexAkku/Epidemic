# Game UI Designer и UI Hierarchy

## Документ и виджеты

UI Document содержит дерево виджетов и styles. Его активная центральная вкладка задаёт контекст UI Palette/Inspector/Hierarchy. Scene Hierarchy относится к сцене и не заменяет дерево UI.

В Palette есть Layout, Display, Controls и Reusable. Выберите конкретный Widget → Add Widget, двойной клик либо DnD на Canvas. Двойной клик категории только раскрывает её. Выбранный контейнер задаёт родителя; обычный виджет задаёт соответствующий родительский контекст.

Kinds: Canvas (корень), Panel, Text, Image, Button, Progress Bar, Slider, Checkbox, Dropdown, Input, Scroll View, Horizontal/Vertical/Grid Layout, Reusable Widget.

| Виджет | Что делает и когда нужен | Как настраивать |
| --- | --- | --- |
| Canvas | Корень и логическая область экрана | Resolution profile и safe area; не заменяет Button |
| Panel | Визуальный контейнер группы | Размер/anchors, фон, дочерние элементы |
| Text | Надпись либо отображение значения | Text, Font, размер, alignment/overflow; для живых данных — binding |
| Image | Картинка/иконка | Импортированный Image, fit, region, tint/opacity |
| Button | Команда пользователя | Текст/изображение, OnClick и target |
| Progress Bar | Доля Health/другого значения | Minimum/maximum/value или native binding |
| Slider | Выбор числа в диапазоне | Minimum/maximum/step/value; OnChange/совместимый binding |
| Checkbox | Логическое переключение | Значение и OnChange; клавиатура Space |
| Dropdown | Выбор из списка | Options и выбранное значение; проверьте открытие/подтверждение |
| Input | Редактируемый текст | Placeholder, maxLength; Enter commit, Escape cancel |
| Scroll View | Ограниченная область длинного содержимого | Высота viewport меньше дочернего контента; wheel и clipping |
| Horizontal Layout | Автораскладка по горизонтали | Дочерние элементы, padding/spacing |
| Vertical Layout | Автораскладка по вертикали | Дочерние элементы, padding/spacing |
| Grid Layout | Сетка повторяющихся элементов | Columns, padding/spacing, размеры дочерних |
| Reusable Widget | Экземпляр общего UI Document | Ссылка на документ и допустимые bindings экземпляра |

Тип виджета определяет доступные поля. Не добавляйте обработчик Button в Canvas ради того, чтобы сделать интерактивным весь экран: создайте подходящий control.

## Canvas

ЛКМ выбирает, Ctrl дополняет выбор. Move/Resize/Rotate задают смысл drag. Snap 8 округляет gesture при публикации, Escape отменяет незавершённый drag. Средняя кнопка панорамирует, колесо масштабирует, Fit возвращает представление. Resolution profile меняет логический размер документа; zoom меняет лишь вид.

Anchors задают привязки к родителю, offsets/size — смещения и размер, pivot — точку опоры преобразований. Для проверки pivot поверните простой прямоугольник. Для адаптивности переключите 1280×720 и 1920×1080 и сравните anchors; resize окна не должен сам переписывать offsets.

## Hierarchy

Откройте через боковую кнопку/View. Canvas — корень; контейнеры держат дочерние элементы. Доступны selection, контекстные операции и DnD reparent без циклов. Copy/Cut/Paste/Duplicate/Delete используют native history; проверьте Undo/Redo перед Save сложной правки.

Reusable Widget ссылается на другой UI Document, например UI/HealthBar. Меняйте источник вместо ручного копирования дерева; экземпляры сохраняют допустимые собственные bindings.

## Preview

Mock Preview показывает native layout с mock-данными, не запускает игру. Live Play использует runtime-публикацию. Настоящий gameplay input проверяйте в Game: авторский Canvas не является вторым игровым циклом.
