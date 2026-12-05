# Otthoni teendők (rmz-home-todo)

Android alkalmazás a háztartás közös teendőihez, céljaihoz és bevásárlólistájához, két (vagy több) telefonon. **Nincs szerver és nincs felhő:** a telefonok a közös Wi-Fi-n, titkosítva szinkronizálnak.

A követelmények a [PRD.md](PRD.md) fájlban vannak.

## Mit tud

- **Ma:** a mai teendők, a lejárt egyszeriek, az e heti „bármikor” teendők és a határidő nélküli célok. Egy érintéssel kipipálható, és az alkalmazás rögzíti, ki végezte el.
- **Hét:** naptári hét vagy a következő 7 nap, napokra bontva és lapozhatóan.
- **Terhelés:** személyenként az összes idő, a kész és a hátralévő idő percben. A kiosztatlan („Bárki”) teendőket egy gombbal kiegyenlítve lehet szétosztani.
- **Alkalmankénti átosztás:** egy ismétlődő teendő egyetlen alkalma átadható a másiknak (pl. „ma te főzöl”), a többi alkalom nem változik.
- **Ismétlődés:** egyszeri, bármikor, naponta, N naponta, hetente kiválasztott napokon (N hetente), hetente egyszer bármikor, havonta.
- **Bevásárlólista:** gyors felvétel mennyiséggel („2 kg alma”) és javaslatok a korábbi tételekből. A *Bevásárlás* kategóriájú feladatok mutatják a lista tételszámát, a lista pedig a következő bevásárlás napját és felelősét.

## Szinkron és biztonság

| | |
|---|---|
| Szállítás | TCP a helyi hálózaton (alapból a 47821-es port). Felderítés mDNS/NSD-vel (`_rmzhome._tcp`), tartalékként kézi IP-cím. |
| Párosítás | ECDH P-256 kulcscsere. Mindkét telefonon megjelenik egy 6 jegyű ellenőrző kód. A háztartás 256 bites kulcsa csak akkor kerül át, ha a meglévő telefonon jóváhagyták, és az új telefon is csak saját jóváhagyás után fogadja el. Közbeékelődő támadásnál a két kód eltér. |
| Titkosítás | Minden üzenet gzip + AES-256-GCM. A hitelesített adat tartalmazza az irányt és a háztartás azonosítóját, így rossz kulccsal semmi nem olvasható és semmi nem íródik. |
| Ütközések | Rekordonként last-writer-wins, hibrid logikai órával. A visszajátszott régi üzenet ártalmatlan, mert az összefésülés idempotens. |
| Kulcstárolás | Android Keystore-ral titkosítva. Felhőmentés és eszközátvitel kikapcsolva. |
| Háttér | Előtérszolgáltatás (`connectedDevice`, alacsony prioritású értesítéssel), így a másik telefon akkor is eléri, ha az alkalmazás zárva van. Kikapcsolható. Módosítás után ~1,5 másodperccel szinkronizál, és 10 percenként is. |
| Tartalék | Titkosított exportfájl (`.rmzhome`), ami bármilyen csatornán (pl. Signalon) átküldhető. Csak párosított telefon tudja megnyitni. |

Korlát: a szinkronhoz mindkét telefonnak ugyanazon a hálózaton kell lennie. Ami közben változik, azt a telefonok a következő találkozáskor fésülik össze, adatvesztés nélkül.

## Első használat

1. **Első telefon:** add meg a neveket → *Létrehozás* (ha kéred, példa feladatokkal).
2. **Második telefon** (ugyanazon a Wi-Fi-n): az első telefonon *Beállítások → Új telefon párosítása*, a másodikon *Csatlakozás egy meglévő telefonhoz*, majd válaszd ki az első telefont.
3. Ellenőrizd, hogy a két kód egyezik, és mindkét telefonon nyomd meg az *Egyezik* gombot. Utána válaszd ki a saját nevedet.

Android 13 vagy újabb rendszeren az alkalmazás értesítési engedélyt kér (ehhez kell a háttérszinkron értesítése), Android 17-től pedig helyi hálózati engedélyt is. Agresszív akkumulátor-kímélő gyártói beállításoknál (pl. Xiaomi, Samsung) érdemes kivenni az alkalmazást az optimalizálásból.

## Build

Követelmények: JDK 17+ (25-tel tesztelve), Android SDK `platforms;android-37.2`, `build-tools;37.0.0`.

```bash
./gradlew :app:testDebugUnitTest   # modell-, kripto-, TCP szinkron- és Robolectric UI tesztek
./gradlew :app:assembleRelease     # app/build/outputs/apk/release/app-release.apk
```

A release APK a debug kulccsal van aláírva, így közvetlenül telepíthető (a Play Store-hoz saját kulcs kell). Fontos: frissítéskor ugyanazzal a kulccsal aláírt APK kell, különben a rendszer nem engedi felülírni.

## Felépítés

- `model/` – tiszta Kotlin:
  - `Models`: rekordok és időbélyeg
  - `Merge`: CRDT összefésülés és hibrid óra
  - `Planner`: alkalmak, összesítés és elosztás
  - `HomeStore`: szálbiztos állapot és műveletek
  - `Format`: magyar szövegek
- `sync/` – tiszta Kotlin:
  - `Crypto`: AES-GCM, ECDH, HKDF
  - `SyncEngine`: keretezés, szinkron, párosítás és exportfájl
  - `SyncController`: a felület felé látható felület
- `data/` – Android:
  - `LanSync`: szerver, NSD és ütemezés
  - `SyncService`: előtérszolgáltatás és indítás bootoláskor
  - `Config`: helyi beállítások és Keystore
- `ui/` – Jetpack Compose képernyők
