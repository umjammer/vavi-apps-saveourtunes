[![Release](https://jitpack.io/v/umjammer/vavi-apps-saveourtunes.svg)](https://jitpack.io/#umjammer/vavi-apps-saveourtunes)
[![Java CI](https://github.com/umjammer/vavi-apps-saveourtunes/actions/workflows/maven.yml/badge.svg)](https://github.com/umjammer/vavi-apps-saveourtunes/actions/workflows/maven.yml)
[![CodeQL](https://github.com/umjammer/vavi-apps-saveourtunes/actions/workflows/codeql-analysis.yml/badge.svg)](https://github.com/umjammer/vavi-apps-saveourtunes/actions/workflows/codeql-analysis.yml)
![Java](https://img.shields.io/badge/Java-8-b07219)

# vavi-apps-saveourtunes

<img alt="logo" src="src/test/resources/duke_sot.png" width="160" />

a daap, raop client and transmitter

## Install

- [maven](https://jitpack.io/#umjammer/vavi-apps-saveourtunes)

## Usage

### Youtube Music → Jolivia → SaveOurTunes → RAOP client (vavi-net-airplay, Music.app etc.)

1. run jolivia `org.dyndns.jkiddo.JoliviaMainer -Djava.net.preferIPv4Stack=true`
2. run vavi-sound-airplay `TestCase#test3` w/ `-Djava.net.preferIPv4Stack=true`
3. run vavi-apps-saveourtunes `TestCase#test1`
   - select provider in the right list  
   - select dropdown `Send to [Reveiver]`
   - click a song in the right list


## References

- [original](https://web.archive.org/web/20070124092138/http://saveourtunes.com/)
- [Jolivia](https://github.com/umjammer/jolivia)
- [vavi-net-airplay](https://github.com/umjammer/jolivia/vavi-net-airplay)

## TODO

---

<sub>image designed by @umjammer, drawn by nano banana</sub>
