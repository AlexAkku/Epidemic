# Debugger, Console, Problems, Build Output и Profiler

## Debugger

Запустите Play, выберите runtime Entity/Graph и поставьте breakpoint на поддержанном узле. Debugger показывает native trace, активный узел, порты и tick. Continue продолжает исполнение, Step Tick продвигает игровой tick, Step to Node использует native debugger semantics.

Wait задаётся native ticks: на Pause они не проходят сами. Авторский выбор узла в Graph Inspector и текущий исполняемый узел — разные selections. После проверки снимите breakpoint, иначе следующий Play может снова останавливаться.

При остановке посередине тика debugger показывает partial state. Game UI публикуется по committed boundary и не обязан показывать каждую промежуточную запись компонента.

## Журналы

Console содержит историю, включая успешные информационные события. Problems предназначена для ошибок/предупреждений; `asset_queued` не должен засорять список проблем. Фильтруйте по severity/session/authoring-runtime и переходите по доступным source links к строке/документу/узлу.

Поздно открытая Console получает доступную ограниченную историю, а не бесконечный архив. Новый Play и перезапуск процесса имеют новые session; не смешивайте их строки как один runtime.

Build Output показывает результат build. Информационная строка в Console не заменяет итоговый статус компиляции.

## Profiler

Показывает доступные Diagnostics/process/renderer metrics. Unavailable означает отсутствие provider, не нулевую нагрузку. Частота представления и native simulation tick различаются. Постоянный пользовательский FPS overlay не считается доставленным только из-за Profiler.

Панели открываются/скрываются через View; скрытие сообщения не исправляет ошибку.
