# F-III AUDIO ADR — один Runtime owner, реальный Windows output

21 ноября 2026. Решение принято для F-III.2, реализация ниже явно отделена от существующей основы.

## Что реально есть

- `EngineRuntime/Audio` предоставляет ISoundRegistry, IAudioRuntime, IAudioBackend, IAudioResourceSource, emitters/listeners/mixer/events. Generic `ReferenceAudioBackend` в `EngineRuntime/Support/src/runtime_support.cpp` хранит voice state: это не аппаратный output.
- `EngineRuntime/Support/Presentation/sound.cpp` имеет настоящий XAudio2 Backend, Resources и Sound facade; использует resource IDs и helper-specific policies. `music.cpp` имеет отдельный XAudio2 engine/master/source voice. LoadPcm валидирует RIFF/WAV и принимает PCM16; весь PCM копируется в память. Это **не music streaming**.
- `pcm_wave.h` проверяет chunks/rates/alignment. `EpidemicPresentationTests` выполняет load/play/pause/end/error и допускает явный SKIP при недоступном устройстве. PASS этого теста без проверки ветки нельзя превращать в доказательство звука на колонках.
- Editor Content media import/Details не доказывает, что Play создал voice. F-II Arena Play не подключает authored audio clips/mixer/UI events. Новый hardware playback в редакторской игре пока Missing.

## Принятое решение

Адаптировать существующий Windows XAudio2 backend к dependency injection действующего AudioRuntime, ProjectFolder clip Resources и mixer descriptors. Не добавлять второй AudioRuntime/voice registry и не использовать Music с отдельным master engine параллельно игровому mixer. Backend implementation следует вынести из Sound-specific фасада с сохранением старых consumers; blast-radius review и regression обязательны в F-III.2. Привязка engine/resource/output lifetime остаётся у native Runtime session.

Audio Clip v1: WAV PCM16 little-endian mono/stereo, sample rate 8–96 kHz, checked block/rate/count, конечный duration, budget bytes. Сохраняются AssetId, source hash, recipe v1, channels/rate/frame count, loop bounds. Music и SFX используют тот же registry. Другие compressed formats могут импортироваться как metadata source только с явным UnsupportedPlayback, пока нет decoder/license/test; нельзя обещать MP3/OGG playback по расширению.

SFX: immutable PCM leases, bounded voice pool и documented stealing (priority, oldest sequence), bus gain/mute, spatial pan через существующий transform source. Music: bounded worker-fed PCM ring/chunks, cancel token и queued-buffer lifetime до callback; никаких file reads/decode в Audio callback. Если streaming vertical не готов, full-buffer preview допускается только как Limited с явным memory/duration limit и не закрывает production streaming DoD.

Runtime GameClock планирует события/loop start/stop; hardware sample clock выводит PCM и не двигает Gameplay. Pause сохраняет music cursor, замораживает gameplay emitters; UI-click на paused overlay разрешается отдельной политикой mixer bus, не новым игровым timer. Stop/Restart отменяют callbacks/jobs, глушат voices, освобождают clip leases и исключают stale session events. Authoring mixer values не переписываются runtime gain.

Device-lost/no-device: наблюдаемый typed error и Silent/Unavailable output state; игра продолжает native simulation, transport UI показывает отсутствие устройства. Voice identity, desired state и hardware state разделяются для безопасного восстановления. Recovery ограничен native audio owner, без busy retry и повторного gameplay effect. События UI OnClick направляются в native event route с generation/widget identity, не в Java Sound API.

## Обязательная вертикаль F-III.2

Import WAV→native validated clip→Save/Open→Play event→реальный XAudio2 output→mixer/pause/stop→Export тот же clip. Доказать counters/cursor/backend state и отдельно ручную слышимость. Проверить malformed/truncated files, limits, no-device/lost-device, voice stealing, music cancellation, close/reopen, 100 start/stop без voices/leases. Права/лицензии source включаются в dependency manifest. На F-III.0 новая audio integration не заявляется готовой.
