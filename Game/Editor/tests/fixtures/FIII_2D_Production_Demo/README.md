# FIII_2D_Production_Demo — общая fixture, baseline v1

21 ноября 2026. Создана из **native F-II Arena**, через production Bridge v4: NewFolder, command43 arena, queued PNG import, Prefab assignment и Save. Никакой другой игровой модели/Java loop нет. Небольшие PNG созданы средствами Java ImageIO как локальные тестовые assets; сторонние картинки и новые лицензируемые библиотеки не добавлялись.

Одна и та же fixture будет расширяться в F-III.1–4. **Сейчас это заготовка, не завершённое F-III demo:** сохранены native Player/Turret, Enemy, Projectile, Spawner, Scene/Graph и существующие Arena behaviors. PNG transparency и typed Prefab bindings уже настоящие. Animation, составной Sprite Prefab, Tilemap, UI screens/HUD, Music/SFX и Export пока отсутствуют. Не выдавать их будущий список за выполненный функционал.

`Scripts/ArenaManagedTurret.cs` взят из текущего `ScriptWorkspace.installArenaFiles`, сохраняет scalar/unary F-II contract. Это source, не built/registered managed generation. Для native baseline сборка C# не нужна; последующие managed проверки используют действующий Build & Register. Project identity и все native IDs сохранены в descriptor/commits, их нельзя вручную менять в binary files.

`ProjectData` и `.epidemic/Cache/images/*.image` — намеренно сохранённые **fixture data**: immutable serialized cooked PNG необходимы для немедленного Play без reimport. Это не старый build или случайный cache, который можно вычистить из fixture. Writer lock и managed bin/obj игнорируются. Папки будущих UI/Animation assets пока не создаются с фиктивным содержимым.

## Открытие и автоматическая проверка

Скопируйте всю папку, включая `.epidemic`, в отдельное рабочее место. Открывайте `Project.epidemicproj` из копии, чтобы не менять эталон при Save/Play. Entry Scene — `FII Arena`; исходная пустая Scene оставлена как обычный второй документ.

`tools/editor-ui-host/tests/FiiiBaselineTests.java` проверяет копию настоящим backend: Open в другом процессе после создания, native Graph Rename→Save→Close→Open с тем же ID, наличие трёх cooked textures и Prefab/Graph, Play→Pause→Step ровно один tick→Stop. Режим `create` умеет воспроизвести bootstrap в **новой, отсутствующей** папке; не перезаписывает существующие проекты. C# companion source включён в fixture отдельно как исходный Arena asset.

Команды компиляции/запуска — в [FIII_BASELINE](../../../../../Development/EditorUI/FIII_BASELINE.md). Ручная квалификация новых F-III features пока не требуется: Designer и новые editors ещё не реализованы.
