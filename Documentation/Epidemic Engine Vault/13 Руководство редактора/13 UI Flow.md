# UI Flow

Flow хранит маршруты между экранами. Screen ссылается на UI Document, а не содержит его независимую копию. Поэтому Palette Flow предлагает Add Screen/Add Transition вместо Button/Text.

## Создание маршрута

1. Создайте UI Documents для меню, HUD и Pause.
2. Add Screen: имя, документ, modal для блокирующего overlay.
3. Задайте entry screen.
4. Add Transition: source/target, событие, нужная widget reference/условие и action.
5. Use for Play назначает Flow проекту. Save сохраняет authoring.
6. Play → Game проверяет исполнение. Двойной клик экрана в авторской схеме редактирует настройки, а не запускает игру.

Перемещайте экран на схеме; выбор сам по себе не должен менять revision. Snap округляет позицию, Escape отменяет drag. При перекрытии ожидается выбор верхнего по рисованию экрана.

## События и диагностика

ButtonClick требует реальную кнопку source-документа. Signal использует имя, совпадающее с native Graph Send UI Signal, например `qa.open`. Нужен правильный активный Flow. Создание перехода не доказывает его выполнение — отдельно запустите источник.

OnEnter может сразу сменить экран. Цикл A→B→A должен завершаться bounded diagnostic, а не зависанием. Unreachable означает отсутствие пути от entry; проверьте маршруты. Удалённую ссылку UI Document нужно восстановить либо переназначить.

## Overlay и сессия

HUD может оставаться под Pause. Modal блокирует нижний input, закрытие возвращает предыдущий экран согласно action. Pause останавливает native clock, Resume продолжает. Restart создаёт новую session, Stop завершает её. Проверяйте tick/input, а не только наличие картинки overlay.
