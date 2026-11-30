# Project Settings, Editor Preferences и будущие панели

Project Settings относится к проекту, Editor Preferences — к рабочему месту. Меняйте только подключённые поля с доступным подтверждением. UI Gallery показывает и схемы будущих функций: видимое поле не гарантирует native backend.

Tools → Code Space Preferences настраивает соответствующий редактор/внешние инструменты. Window → Save/Restore/Reset panel layout относится к окнам, а не к составу Scene.

## Ограничения

Animation, Animation Properties/Timeline, Sprite / Sheet, Tilemap, Material, Audio Mixer, Build / Export и Agent Workspace зарегистрированы в оболочке. Полноценный authoring/export workflow не заявляется только по наличию их вкладок. Disabled/planned действия не являются готовым функционалом.

Scene Layers и Code Symbols/References имеют ограниченный/неполный профиль. Реальные C# build, Sprite assignment, Renderer и UI Designer не делают автоматически готовыми Animation editor, LSP и экспорт игры.

Следующие F-III блоки этим руководством не начинаются. ADR про audio/render/export описывают путь разработки, а не доставленную функцию. При подключении новой панели обновляйте её инструкцию и [[16 Карта всех панелей]].
