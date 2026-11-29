# F-III DATA ADR — native authoring и persistence

21 ноября 2026. Решения приняты для реализации F-III; **UI Document/Flow реализованы в F-III.1; остальные новые форматы ожидают свои этапы**. Основание: `69f8d4b`, [baseline](FIII_BASELINE.md). F-II остаётся frozen в своём профиле.

## Владельцы и форматы

EditorProject остаётся владельцем документов, ProjectFolder — sources, visual metadata, cooked generations и общего порядка history. EditorWorkspace — единственный командный вход. Runtime получает immutable compiled resources и создаёт session-owned instances. Java/JCEF держит input drafts, selection и transient preview, без сохраняемой копии модели.

Ниже названия **проектируемых** типов, не утверждение об их наличии в текущем API. Все новые типы получают собственный type tag и version `1.0.0`; несовместимое изменение требует новой major version. Source metadata проходит существующий Serialization/commit-last путь, не произвольные JSON из UI.

| Тип / версия | Native owner, storage и stable identity | Undo / зависимости | Play / exporter / миграция |
|---|---|---|---|
| UI Document v1 | EditorProject, новый DocumentKind=3; архив, DocumentId + WidgetId | Workspace EditRequest; parent/order/layout/style/binding/events одной моделью; ссылки в DependencyIndex | Native compiled widget tree; exporter читает тот же compiler output; старые проекты получают пустой список UI docs |
| UI Flow v1 | EditorProject, DocumentKind=4; DocumentId + ScreenId/TransitionId | Одна транзакция на flow gesture; refs на UI Document, WidgetId, Graph operation и typed targets | Native screen stack, focus restore, transition predicates; export использует ту же таблицу; отсутствие Flow не меняет F-II Play |
| Sprite Layer v1 | ProjectFolder visual metadata, ключ Prefab AssetId + существующий Prefab node ID + SpriteLayerId | Расширение AssetEditRequest; texture/RegionId/MaterialId refs; одна транзакция на gesture | Projection в существующие Runtime Scene nodes; exporter читает frozen visual metadata; старый root PrefabSpriteBinding мигрирует в один слой, не остаётся вторым владельцем |
| Sprite Sheet/Atlas | Существующий SpriteSheetDefinition/Region; AssetId + persistent RegionId; source index | Уже ProjectFolder AssetEditRequest и Folder Undo; сохранять tombstones; atlas — derived immutable resource | BuildGrid/Reconcile/Pack/ComposeAtlasPbgra переиспользуются; packed position не identity; новый recipe version при изменении pixel rules |
| Tilemap v1 | EditorProject, DocumentKind=5; DocumentId + TileLayerId, cells с RegionId | Bounded chunk map; один Paint stroke — один EditRequest; refs на sheet/material | Общий native culling/draw compiler; derived chunks в cooked package; отсутствующий документ ничего не создаёт |
| Animation Clip 2D v1 | EditorProject, DocumentKind=6; DocumentId/ClipId, stable track/key IDs | Frame/region/layer/property refs; один timeline gesture — одна команда | Native integer-tick sprite/property sampler; тот же cooked clip в Export; не подмена skeletal evaluator |
| Animation Controller 2D v1 | EditorProject, DocumentKind=7; DocumentId + AnimationStateId/transition IDs | Typed parameters, clip refs, ordered transitions, cycle/limit validation | Один session-owned animator, sampling от GameClock; новый ресурс, existing Animator ABI не меняется молча |
| Font v1 | ProjectFolder SourceAsset + immutable cook metadata; AssetId | AssetEditRequest/import history; source hash, family/style, fallback refs, glyph policy | Approved local font source, native DirectWrite; export включает bytes/license; нельзя полагаться на наличие шрифта у игрока |
| Material2D v1 | EditorProject, DocumentKind=8; DocumentId как MaterialId | Typed tint/alpha/blend/filter/UV/nine-slice, texture refs | Immutable native material descriptor, общий Scene/Game/Export draw path; нет произвольного shader кода |
| Audio Clip v1 | ProjectFolder SourceAsset, AssetId + cook recipe/hash | Source lifecycle и asset history, bounded WAV metadata | Immutable PCM resource; runtime voice handles не сохраняются; существующий WAV source не означает active voice |
| Audio Mixer v1 | EditorProject, DocumentKind=9; DocumentId + BusId | Bus tree, gain/mute/route, cycle/finite limits; AudioClip refs | Native audio owner; exporter тот же mixer compiler; отсутствующий mixer означает один default bus |
| Build Profile v1 | EditorProject, DocumentKind=10; DocumentId + profile ID | EditRequest; entry Scene/UI Flow, roots, target/config/managed policy; DependencyIndex | Build coordinator потребляет immutable snapshot; runner читает compiled manifest; machine output path остаётся editor preference, не portable game ref |

Номера 0/1/2 Scene/Prefab/Graph сохраняются. Добавление variant alternatives без явного wire mapping запрещено: сегодня `EditorDocument::Kind()` использует `data.index()`. Новые DTO поддерживают capability/version handshake до открытия нового вида документа.

## Совместимость и transaction boundary

- До добавления первого нового DocumentKind поднять authoring archive schema с текущей 1.0.0 на **2.0.0** с reader migration существующего архива; source index с 1.4.0 на **1.5.0** для layers/font/audio recipes. Descriptor/commit 1.0.0 не менять без необходимости; записи нового архива публикуются commit-last. Не менять текущий формат в F-III.0.
- Проверить реальные version dispatch в `project_archive.cpp` и `project_folder.cpp` при реализации. Reader нового формата принимает старый, сохраняет Project/Asset/Node IDs, names, refs и history semantics; old reader обязан явно отказать unknown schema, сохранив исходные файлы. Тестировать это до публикации новых форматов. Не открывать новый проект старым writer с «пропуском неизвестного».
- Жест состоит из transient preview и одного bounded commit. C++ повторно проверяет generation/revision, типы, limits, finite/range, unique IDs, parent cycles, foreign refs, scope и Play guard. Invalid batch не меняет dirty/history/revision. Save либо коммитит валидные drafts, либо отказывает с полем; UI не сохраняет их отдельно.
- Combined Prefab node/visual edit готовит обе candidates до публикации и входит в существующий Folder history одним шагом. Не сохранять half-applied Document и VisualState. Delete refs оставляет диагностируемый Missing/tombstone либо выполняет явное переназначение; никогда не привязывать освободившийся ID к другому объекту.
- DependencyIndex получает typed edges всех новых readers: UI→Font/Sprite/Graph/target, Flow→UI, Layer→texture/region/material, Animation→layer/region, Tilemap→sheet/material, Mixer→clip, Build→roots. Export использует transitive closure тех же edges; runtime handles/session IDs не входят в archive.

## Runtime publication и input

Текущий PlayRuntimeSnapshot — debugger projection, может быть partial tick. Для game UI потребуется отдельная immutable **committed publication** после завершения native tick и очереди gameplay mutations: session generation, tick, publication revision, typed values, computed layout и flow/focus state. Breakpoint посередине tick оставляет последнюю committed публикацию и явную пометку DebugPartial; не выдаёт текущий Health рядом со старой Money за согласованный HUD. Stop уничтожает runtime bindings и возвращает authoring preview.

Native input router сначала делает UI hit-test/focus по той же layout publication, затем передаёт только непоглощённый gameplay input. Focus identity включает session/screen/widget generation; blur, destroy, transition и Stop сбрасывают capture/held keys. Нужны pointer, wheel, navigation, Unicode text/composition и native IME integration. Существующий GameView key/pointer reset — полезный транспорт, **не готовая widget focus/IME система**.

## Минимальный slice и отсрочка UI roundtrip

В F-III.0 безопасный UI Document transaction/save/reopen пока отсутствует: DocumentData и archive знают только три вида, нет native widget validator/compiler. Добавлять пустой JSON «UI документ» означало бы обойти owner. Вместо этого baseline выполняет настоящий native Graph Rename→Save→Close→Open и Arena Play/Pause/Step/Stop на копии общей fixture. Первый implementation slice F-III.1 должен закрыть UI Document schema→EditRequest→Undo→Save→new-process Open→native runtime publication до широкого Canvas batch. Gate F-III.1 этим ADR не закрывается.

## Уточнение реализации F-III.1 — 22 ноября 2026

UI Document/Flow v1 находятся в `Game/Composition/game_ui`; архив EditorProject v2 включает их, reader v1 сохраняется. UI-таблица/quoted DTO — bounded native schema, а не отдельный Java writer. Все изменения идут через Workspace; Java owns только drafts/selection/gesture preview. Compiled draw projection не сохраняется вместо authoring. Snapshot values публикуются после полного native tick и synchronization; debugger partial не подменяет committed публикацию.

Фокус сбрасывается при screen transition/blur; Back сохраняет экранные контролы, но не старый capture. Keyboard routing выполняется по актуальному native focus, а не по задержанному Java DTO. UI gameplay effects queued в тот же Runtime tick/event/ComponentStore. Reusable references/overrides компилируются из тех же UI документов, без второй сохранённой модели. Ограничения и проверки описаны в [FIII1_REPORT](FIII1_REPORT.md); owner gate ещё pending. Export reader/Windows runner проверяются в F-III.3–4.

## Контракт исполнения и снимков — принят владельцем 29 ноября 2026

В ручном проекте владелец повторно наблюдает последовательное нанесение урона экземплярам в разные игровые тики и принимает это поведение как неблокирующее для F-III.1. Предыдущее требование одинакового тика для любых одинаковых экземпляров отменено. Это **не** доказательство точной причины, фиксированной задержки «один тик на Entity» или неизменности порядка добавления между всеми проектами. Native/packaged regression с пятью экземплярами действительно проходит с общим тиком: обе наблюдаемые конфигурации надо учитывать, а результат fixture не переносить на неизвестный проект.

По действующему C++ коду активации имеют отдельные VM state, instruction/native-call budget, wait и due time. `GraphTask::ExecuteStep` возобновляет свою активацию; незавершённое исполнение планируется через `NextDue`, с минимум одним fixed step. Поэтому одинаковая форма графа не является барьером между активациями. Конкретная разбежка из пользовательского проекта этим чтением кода не локализована. `PlaySession::DebugGate` дополнительно может остановить активации внутри тика. Ни Java render timer, ни UI polling не определяют время исполнения.

Принятые ограничения для разработки проектов:

- Несколько независимых Graph activation не образуют атомарную транзакцию. Не строить AoE, одновременный обмен ресурсами или сетевой barrier на предположении, что одинаковый узел всех Entity исполнится в одном тике.
- Каноническое состояние определяется **после завершённого native tick**. Если A уже получил урон, а B получит его позже, снимок с A=93/B=100 является допустимым завершённым состоянием этого тика. Для настоящего AoE это нежелательная игровая семантика, хотя само по себе не доказывает недетерминизм.
- Атомарный AoE должен вычислять упорядоченный набор целей и применять весь набор эффектов одной native gameplay операцией/транзакцией до публикации тика. **Универсальный AoE batch API здесь не реализован**; пока нельзя обещать такую атомарность для отдельных Graph activation. Это отдельная будущая задача, когда проект потребует атомарные массовые эффекты.
- `PlayRuntimeSnapshot` является debugger projection. Breakpoint/Step to Node могут показывать partial tick; Game UI в таком случае сохраняет последнюю committed publication. Debugger projection не использовать как canonical save/network/replay snapshot.
- Authoring Save сохраняет проект, а не игровую сессию. Полный runtime Save/Load/replay ещё не реализован. Будущий checkpoint должен включать не только ComponentStore, но и native tick, tick-stamped input/events, стабильные IDs и порядок очередей, VM continuations, due/wait, pending effects и фиксированную конфигурацию budgets/версий. Одного Health для восстановления исполнения недостаточно.
- Детерминизм проверять сравнением **полной последовательности состояний по тикам** при одинаковом исходном проекте, входах и конфигурации. Не заменять такую проверку визуальной одновременностью и не закреплять текущую задержку одного проекта как переносимую константу.

Scheduler, budgets, gameplay code и существующие replay-регрессии в этой доработке не меняются. Ограничение принято владельцем; утверждение о детерминизме его конкретного проекта без replay не делается.
