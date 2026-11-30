# Code Space, Code Properties и Type Registry

## Исходники

Code Space предоставляет Platform Editor: текст, подсветка, поиск, undo текста, Save/close и синхронизацию с внешними файлами. Откройте `.cs` из Scripts либо File → Open C# / Open With. New C# Class создаёт исходник проекта.

Ctrl+C/X/V — текстовые операции, Ctrl+Y — Redo, Ctrl+Delete — удаление строки. При одновременном внешнем изменении файла и локальном draft разрешите conflict, сохранив нужную версию.

Open With / Code Space Preferences задают внешние инструменты. VS Code проверен владельцем; фактический запуск отсутствующего Rider не заявляется. Rider не включён в поставку.

## Build & Register

1. Остановите Play, сохраните код.
2. Build → Build & Register C# запускает реальный .NET SDK build.
3. Ошибки смотрите в Build Output/Problems с переходом к строке.
4. Успех регистрирует native descriptors; тип доступен в Type Registry и Components Prefab.
5. Добавьте компонент, задайте поля, Save, Play.

При неудаче может остаться прежнее успешное поколение. Use last successful generation — явный выбор старого кода, а не успех нового build. Cancel C# Build отменяет owned build. Изменение schema используемого компонента может требовать миграции.

## Панели и ограничения

Code Properties показывает read-only имя/путь/UTF-8, длину, Saved/Modified, managed build state и число зарегистрированных типов. Поля компонентов меняются в Prefab/Scene Inspector.

Type Registry показывает native схемы; прикрепляйте тип через Components. Code Symbols/Code References не обещают полноценную LSP-навигацию: принятый offline профиль не поставляет LSP/Rider backend. Автоматический find-usages/refactor всего C# проекта не заявлен.

Runtime использует native lifecycle успешного поколения и ограниченный scalar/unary профиль. Java управляет сессией, но не исполняет managed gameplay. Stop освобождает handles прежней runtime session.
