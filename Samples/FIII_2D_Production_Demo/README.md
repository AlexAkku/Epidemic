# FIII_2D_Production_Demo — общая fixture

23 ноября 2026. Исходный native F-II Arena расширен в F-III.1 через production Bridge v4: импорт Noto Sans, UI Starter и Save. Project identity и исходные Arena IDs сохранены; документы и бинарные commits не редактировались вручную.

Содержит Player/Turret, Enemy, Projectile, Spawner, Scene/Graph, три настоящих PNG, UI/HealthBar, UI/MainMenu, UI/HUD, UI/Pause, UI/GameOver и UI/GameFlow. UI читает native Health/Money/Wave и вызывает native damage/award/purchase. Java не владеет игровым временем или состоянием.

`Content/UI/Fonts/NotoSans.ttf` — обычный импортированный asset. Лицензия — `Licenses/NotoSans-OFL.txt`; источник и закреплённый SHA512 — в `tools/editor-ui-host/resources/epidemic/editor/fonts/README.md` репозитория.

`Scripts/ArenaManagedTurret.cs` — исходник существующего scalar/unary F-II contract, не собранная managed generation. Для native demo C# SDK не нужен. Animation, составной Sprite Prefab, Tilemap, Music/SFX и самостоятельный Game Export относятся к последующим блокам и здесь ещё не реализованы.

`ProjectData` и `.epidemic/Cache/images/*.image` — намеренные fixture data: versioned authoring и immutable cooked PNG/font, необходимые для открытия и Play без reimport. Их нельзя удалять как случайный build cache. Writer lock и managed bin/obj игнорируются.

## Использование

1. Скопируйте всю папку, включая `.epidemic`, в отдельное место. Не редактируйте эталон.
2. Откройте `Project.epidemicproj` новым Editor. Entry Scene — `FII Arena`; initial UI — `UI/GameFlow`.
3. Нажмите Play и откройте Game: главное меню останавливает native clock; «Начать» открывает HUD. Проверьте Damage, Earn, Purchase, Pause/Resume и Game Over/Restart.

Полная инструкция — [FIII1_MANUAL_QA](../../Development/EditorUI/FIII1_MANUAL_QA.md), статус — [FIII1_REPORT](../../Development/EditorUI/FIII1_REPORT.md).

Автотест `GameUiTests` имеет режимы install/verify/reopen: install дополняет новый baseline штатными native-командами; verify работает на копии; reopen проверяет эту копию в новом процессе. `FiiiBaselineTests verify` дополнительно проверяет исходный Arena, native Save/Open и Pause/Step/Stop. Автоматические результаты не заменяют ручную приёмку.
