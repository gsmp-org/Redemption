# Redemption - System żyć i kar

Plugin dla **Paper 26.2** (działa również na **Folia**, `folia-supported: true`).

Każdy gracz ma określoną liczbę żyć. Śmierć odejmuje życie, zabójstwo gracza daje życie zabójcy.
Gracz, który zejdzie do 0 żyć, traci możliwość normalnej gry i wybiera jedną z trzech ścieżek odkupienia:

| Ścieżka | Opis |
|---|---|
| **Więzienie 1h** | `/zycia wiezienie` - obowiązkowy pobyt w strefie AFK przez 60 min czasu online. Po odbyciu wraca z 1 życiem. |
| **Wykup 10 000 G$** | `/wykup` - atomowe pobranie kwoty przez Vault. Natychmiast wraca z 1 życiem. |
| **Gułag 1v1** | `/gulag dolacz` - automatyczne pojedynki na arenie. Wygrana przywraca 1 życie. |

## Budowanie

Wymagania: **JDK 25** (kompilacja) oraz Maven 3.9+. Paper API 26.x jest zbudowane na Javie 25,
a bytecode pluginu jest generowany dla **Javy 21** (`--release 21`).

```bash
mvn -B clean package
# wynik: target/redemption-1.0.0.jar (zawiera shadowane HikariCP, sterowniki SQLite i MySQL)
```

Testy jednostkowe: `mvn test`.

## Instalacja i konfiguracja

1. Wrzuć `redemption-1.0.0.jar` do `plugins/`. Opcjonalnie zainstaluj **Vault** i ekonomię (np. EssentialsX / CMI).
2. Uruchom serwer - powstaną `plugins/Redemption/config.yml` i `messages.yml`.
3. Ustaw punkty (stojąc w odpowiednich miejscach):

```text
/livesadmin setjailspawn            # spawn strefy AFK / więzienia
/livesadmin setgulag pos1           # narożnik 1 areny (zapisywany jako blok)
/livesadmin setgulag pos2           # narożnik 2 areny
/livesadmin setgulag spawn1         # punkt startowy zawodnika 1
/livesadmin setgulag spawn2         # punkt startowy zawodnika 2
```

4. Dostosuj `config.yml` (limity żyć, czas więzienia, koszt wykupu, promień strefy, komendy dozwolone w karze)
   i wykonaj `/livesadmin reload`. Zmiana sekcji `storage` wymaga restartu.

### Kluczowe wartości `config.yml`

| Klucz | Domyślnie | Znaczenie |
|---|---|---|
| `lives.starting` / `lives.max` | 3 / 3 | Start i limit żyć |
| `lives.death-penalty` | 1 | Utrata żyć po śmierci |
| `lives.pvp-kill-reward` | 1 | Nagroda dla zabójcy (gracza) |
| `lives.release-lives` | 1 | Liczba żyć po odbyciu kary / wykupie / wygranym Gułagu |
| `jail.duration-seconds` | 3600 | Czas w strefie AFK (online) |
| `jail.zone-radius` | 30 | Promień strefy kary wokół spawnu |
| `economy.buyout-cost` | 10000.0 | Koszt wykupu w G$ |
| `arena.countdown-seconds` / `arena.max-fight-seconds` | 5 / 300 | Odliczanie i limit czasu walki |
| `storage.type` | sqlite | `sqlite` lub `mysql` (HikariCP) |

## Komendy

| Komenda | Uprawnienie | Działanie |
|---|---|---|
| `/zycia` | `redemption.use` | Status żyć i ścieżki odkupienia |
| `/zycia wiezienie` | `redemption.use` | Wybór strefy AFK (tylko przy 0 żyć) |
| `/wykup` | `redemption.use` | Wykup powrotu za G$ |
| `/gulag [dolacz\|opusc\|status]` | `redemption.use` | Kolejka Gułagu |
| `/livesadmin set <gracz> <ilość>` | `redemption.admin` | Ustawia życia |
| `/livesadmin get <gracz>` | `redemption.admin` | Podgląd stanu gracza |
| `/livesadmin setjailspawn` | `redemption.admin` | Zapisuje spawn strefy kary |
| `/livesadmin setgulag <pos1\|pos2\|spawn1\|spawn2>` | `redemption.admin` | Zapisuje punkt areny |
| `/livesadmin reload` | `redemption.admin` | Przeładowuje config i messages |

## API dla innych pluginów

```java
RedemptionAPI api = RedemptionAPI.get();
api.addLife(uuid, 1).thenAccept(lives -> { /* nowa liczba żyć */ });
api.removeLife(uuid, 1);
api.getLives(uuid).thenAccept(lives -> { /* ... */ });
api.getCachedLives(uuid);        // bez I/O, OptionalInt
api.getStatus(uuid);             // ALIVE / ELIMINATED / JAIL
```

Zależność w `plugin.yml` innego pluginu: `depend: [Redemption]` lub `softdepend: [Redemption]`.

## Architektura i wielowątkowość

- **Schedulery:** wszystko przez `core/Schedulers` - `EntityScheduler` (stan i teleporty gracza, licznik więzienia),
  `GlobalRegionScheduler` (odliczanie i limit walki Gułagu), `AsyncScheduler` (autozapis).
  `BukkitScheduler` nie jest używany.
- **Teleporty:** wyłącznie `teleportAsync` z przyczyną `PLUGIN`. Ograniczenia strefy kary ignorują teleporty pluginowe, blokują resztę.
- **Baza danych:** HikariCP, zapytania na dedykowanej puli I/O. Dane są w pamięci (cache) i zapisywane
  w tle co `lives.autosave-seconds` oraz przy wyjściu gracza. SQLite używa WAL.
- **Stan gracza:** `PlayerState` synchronizuje każdą zmianę na obiekcie. Wykup i przywrócenie są warunkowe:
  jeśli gracz nie jest już w karze, pobrana kwota jest natychmiast zwracana.
- **Ograniczenia kary:** blokada niszczenia/stawiania bloków, interakcji, upuszczania przedmiotów, ataków poza Gułagiem,
  opuszczania strefy i areny, teleportacji innych niż pluginowe oraz komend spoza `allowed-commands`.

## Wymagania

- Paper / Folia **26.2**, Java **21+** (serwer 26.x działa na Javie 25)
- Vault (opcjonalnie - bez niego wykup jest niedostępny)
