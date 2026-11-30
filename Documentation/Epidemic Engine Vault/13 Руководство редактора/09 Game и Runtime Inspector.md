# Game, Game Controls, Runtime Inspector и Game Session

Play создаёт native runtime-копию проекта. Game показывает её через native Renderer. Несколько Game-окон обслуживают одну сессию, input и clock, а не создают несколько игр. Game Controls управляет этой же сессией; Game Session/Runtime Inspector показывают native данные.

## Управление

| Действие | Результат |
| --- | --- |
| Play | Начать runtime session согласно подтверждённому authoring/build state |
| Pause | Остановить native gameplay clock; UI/представление продолжают отвечать |
| Step Tick | Продвинуть один native tick на паузе, не один repaint |
| Restart | Новая session с исходными авторскими значениями |
| Stop | Завершить runtime и вернуться к authoring |
| Time 0.5x/1x/2x | Изменить native time-scale |
| Fit / фиксированное разрешение | Изменить размер представления, не скорость симуляции |
| Present 60/120 FPS | Частота представления кадров, не gameplay tick |

Нажмите на Game для фокуса. WASD/стрелки идут игре, Escape освобождает ввод. Ввод текста в игровом UI не должен одновременно двигать персонажа. При переключении окна не должно залипать движение.

## Live-поля

Выберите runtime Entity и компонент. Поля read-only, приходят из native session. Сравнивайте Health/Position/currency после native tick. На breakpoint посередине тика debugger может показывать partial state; игровой UI использует последнюю committed публикацию.

Health=93 в игре и Health=100 в авторском Prefab нормально: Stop не переносит урон в проект.

## Несколько Entity

Независимые Graph activation могут совершать эффект в разные ticks. Не гарантируется одинаковый tick урона только из-за одинакового Prefab; не фиксируется и задержка «один тик на Entity». Для атомарного AoE нужна одна native операция/транзакция над набором целей. Визуальная неодновременность сама по себе не означает недетерминизм. Checkpoint требует scheduler/VM/event state, не только значения компонентов.
