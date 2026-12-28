[![Release](https://jitpack.io/v/umjammer/vavi-apps-saveourtunes.svg)](https://jitpack.io/#umjammer/vavi-apps-saveourtunes)
[![Java CI](https://github.com/umjammer/vavi-apps-saveourtunes/actions/workflows/maven.yml/badge.svg)](https://github.com/umjammer/vavi-apps-saveourtunes/actions/workflows/maven.yml)
[![CodeQL](https://github.com/umjammer/vavi-apps-saveourtunes/actions/workflows/codeql.yml/badge.svg)](https://github.com/umjammer/vavi-apps-saveourtunes/actions/workflows/codeql.yml)
![Java](https://img.shields.io/badge/Java-25-b07219)

# vavi-apps-saveourtunes

<img alt="logo" src="src/test/resources/duke_sot.png" width="160" />

a daap, raop client and transmitter

## Install

- [maven](https://jitpack.io/#umjammer/vavi-apps-saveourtunes)

## Usage

### Youtube Music → Jolivia → SaveOurTunes → RAOP client (vavi-net-airplay etc.)

1. run jolivia `org.dyndns.jkiddo.JoliviaMainer -Djava.net.preferIPv4Stack=true`
2. run vavi-sound-airplay `TestCase#test3` w/ `-Djava.net.preferIPv4Stack=true`
3. run vavi-apps-saveourtunes `TestCase#test1`
   - select provider in the right list  
   - select dropdown `Send to [Reveiver]`
   - click a song in the right list

### GUI made of `javax.sound.sampled` lines

`ourtunes.gui.LineGUI` is like `GUI`, but made only of a `TargetDataLine` (source) and a `SourceDataLine` (client).

1. run a client, e.g. vavi-sound-airplay `TestCase#test3`
2. run `ourtunes.gui.LineGUI` w/ `-Djava.net.preferIPv4Stack=true`
   - select a source in the left list: a DAAP server in the local network, or "Jolivia"
     - "Jolivia" reads YouTube Music by itself, no server is needed. change it by `-Djolivia.musicStoreReader=...`
     - `-Dourtunes.servers=host:port,...` adds servers mDNS can't find
   - select `Send to [Client]`, then click a song
   - "Play" (default) plays a song on this computer, by the default audio output
   - "Download" saves a wav file into `~/Music/ourTunes`

### as `javax.sound.sampled` spi

each AirPlay client (e.g. vavi-sound-airplay) in the local network is a mixer named "AirPlay: " + its name.
choose a client by choosing a mixer, its `SourceDataLine` sends audio to the client.

```java
Mixer.Info[] clients = Arrays.stream(AudioSystem.getMixerInfo()).filter(i -> i.getName().startsWith(RaopMixer.PREFIX)).toArray(Mixer.Info[]::new);
AudioFormat format = new AudioFormat(44100, 16, 2, true, false); // the only one supported
SourceDataLine line = AudioSystem.getSourceDataLine(format, clients[0]);
line.open(format); // connects to the client
line.start();
line.write(buffer, 0, length);
line.drain();
line.close();
```

- each DAAP server is a mixer named "DAAP: " + its name, its `TargetDataLine` is the one of [Jolivia](https://github.com/umjammer/jolivia)
- the search starts at the first `getMixerInfo()`, clients and servers appear some seconds later, so call it again
- a client buffers about 3 seconds, `stop()` and the controls (`MASTER_GAIN`, `MUTE`) are late by that
- `write` throws `IllegalStateException` when the client has gone
- for Youtube Music, read from the `TargetDataLine` of [Jolivia](https://github.com/umjammer/jolivia) (`jolivia.sound`)

## References

- [original](https://web.archive.org/web/20070124092138/http://saveourtunes.com/)
- [Jolivia](https://github.com/umjammer/jolivia)
- [vavi-net-airplay](https://github.com/umjammer/jolivia/vavi-net-airplay)

## TODO

---

<sub>image designed by @umjammer, drawn by nano banana</sub>
