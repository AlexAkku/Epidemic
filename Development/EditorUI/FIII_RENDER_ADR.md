# F-III RENDER ADR — Scene / Game / Export

21 ноября 2026. Design decision для последующей реализации; [аудит и результаты](FIII_BASELINE.md).

## Подтверждённая основа

`EngineRuntime/Support/Presentation/renderer.cpp/.h` — настоящий Windows D3D11/DXGI/D2D/DirectWrite backend, связанный с Runtime Renderer через FrameDriver. Есть CreateTexture/Texture, Sprite, Text/Paragraph, transforms, opacity, rectangular clipping и capture; texture lifetime удерживается recorded commands. `tools/editor-ui-host/native_viewport.cpp`, `ScenePreview` и JNI/JAWT обслуживают отдельные native surfaces. Нельзя создавать параллельный GPU renderer в Swing/JS или переносить D3D calls в Bridge callback.

На baseline F-III.0 Texture рисовал всю текстуру; native ScenePreview загружает thumbnail полного cooked image, без UV rect в PreviewSprite. PlaySprite валидирует region и возвращает bounds, но это ещё не доказывает crop при рисовании Game View. CPU ExtractPbgra/ComposeAtlasPbgra проверены отдельно; named Sprite использует собственный atlas helper. Единый authored layer/region/material/UI contract не реализован. Text использует системный Segoe UI и cache size/weight; наличия DirectWrite недостаточно для portable Font Asset, fallback/license/IME или UI layout. Отсутствующую передачу UV нужно закрыть в F-III.2 до квалификации sheets/animation.

## Выбранный общий draw contract

Новый native immutable DrawList2D v1 компилируется из authoring preview либо committed Runtime publication. Это внутренний адаптер существующего Renderer, не новый публичный Engine ABI или registry. Scene preview, Game View и Windows runner должны вызывать один compiler и backend adapter.

Каждая команда содержит stable source identity для diagnostics/picking, ordered sort key, transform, premultiplied tint/opacity и clip stack. Sprite содержит leased texture resource + normalized UV rect, pivot, dimensions, material descriptor; nine-slice расширяется в bounded quads. Текст содержит leased font collection, Unicode string, metrics/layout, color, wrapping/alignment/overflow; renderer не повторяет layout по Java координатам. Layer order: world background/tile layers/sprites, затем screen UI; tie-break — explicit order и stable ID, не hash-map iteration. Transparent/disabled hit policy хранится в layout, не выводится из RGB.

Material2D v1: bounded tint/opacity, blend (premultiplied alpha/opaque/additive), nearest/linear filtering, UV transform и clip; неподдерживаемый property отвергается, не молча игнорируется. Нужны UV-quad/tint/blend extensions имеющегося backend, общий atlas resolver и reference checks. ScenePreview и Play не обязаны иметь одинаковую камеру, но используют одинаковые UV/material/layout semantics.

UI reference resolution 1280×720/1920×1080 + aspect/letterbox policy — native layout units. Перевод physical pixels/DPI делает surface adapter один раз. Input выполняет обратное преобразование той же матрицей. Nested rectangular scissor поддерживается backend; bounds и hit-test детерминированно вычисляет native layout. Complex mask вне v1 и явно Disabled. Empty/negative/nonfinite geometry и excess clip depth отклоняются до draw.

## Текст и анимация

Font source TTF/OTF проходит ProjectFolder import/hash/license gate; DirectWrite custom font collection использует approved package bytes, не произвольный OS path из JS. F-III минимум: латиница/кириллица/цифры, combining/IME в объявленном поднаборе, измерение/перенос и fallback диагностика. Cooked font resource хранит source/hash/metrics policy; runtime glyph cache с bounded eviction — derived, не authoring. Наличие системного Segoe UI не считается Font asset roundtrip. Полный shaping всех письменностей не обещается.

Существующие Animation evaluator/pose interfaces сохраняются. Sprite clips получают конкретный native sampler: integer tick/key boundaries, stable track targets и deterministic transitions; sampled frame/transform/material подаётся общему draw compiler. Animator обновляется один раз от Runtime GameClock, preview scrub — от отдельной editor preview позиции, которая не продвигает игру. Нулевой skeletal evaluator не заменяет sprite sampling.

## Потоки, transport и lifetime

Decode/cook/font IO выполняются bounded workers. Owner готовит immutable resources; GPU upload/draw/dispose выполняется на owner/render thread текущей surface, после generation validation. Close/Stop/Reset отменяют jobs, поздние результаты не публикуются, fence/leases удерживают textures/fonts до окончания использования. Detached editor windows делят Runtime session, но имеют собственные surfaces.

IPC envelope v4 сохраняется. Small DTO сообщают IDs, revision, dimensions и capability; большие BGRA/atlas/glyph payload не идут base64/hex в poll. Основной путь preview — существующая native viewport/leased resource, расширенная для нужного document kind. Rete/JCEF остаётся editor-only; JS не получает filesystem path/OS mapping handle. Если потребуется blob mapping, сначала отдельный bounded, nonce/generation/lifetime протокол и измерение; такой канал сейчас **не реализован и не квалифицирован**.

## Проверки при реализации

До широкого F-III.1 batch: один native widget bound→draw→hit-test→action с committed publication, focus/blur и Save/Open. F-III.2: один layer с UV/tint и portable font, реальный animation frame change, texture reimport/lease release. Затем Scene/Game parity, clipping/order, 100/150% DPI, resize/independent HWND, renderer dispose и Export parity. Нынешний smoke проверяет существующий Game View, не эти будущие функции.

## Реализованный UI slice F-III.1

Native `composition::ui::Frame` с version/source IDs, bounds/clip/style/text/resources — UI slice выбранного draw contract. `GameUiPresenter` использует существующий Renderer в Canvas и Game View. Добавлены TextureRegion/tint/9-slice и DirectWrite in-memory collections с реальными imported TTF/OTF bytes. Source hash/cooked key, font/image bounds и budgets валидируются; bundled Noto Sans имеет SHA512/OFL и offline package path. Layout, hit test, popup, focus и gameplay dispatch не перенесены в Swing/JS. Общий world DrawList2D/layers/animation/material slice остаётся F-III.2; отдельный Windows runner и parity — F-III.3–4. Фактическая квалификация и ограничения: [отчёт](FIII1_REPORT.md).
