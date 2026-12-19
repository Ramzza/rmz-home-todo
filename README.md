# Otthoni teendők (rmz-home-todo)

Android alkalmazás a háztartás közös teendőihez, bevásárlólistájához, receptjeihez, heti menüjéhez és leltárához, két (vagy több) telefonon. **Nincs szerver és nincs felhő:** a telefonok a közös Wi-Fi-n, titkosítva szinkronizálnak.

A követelmények a [PRD.md](PRD.md) fájlban vannak.

## Mit tud

- **Ma:** a mai teendők, az e heti „bármikor” teendők és a határidő nélküli célok. Egy érintéssel kipipálható, és az alkalmazás rögzíti, ki végezte el (utólag javítható). A nyilakkal vagy a dátumra koppintva bármelyik nap megnézhető, így pl. a holnap is megtervezhető; az új feladat a választott napra kerül.
- **Áthozás:** az egyszeri teendő, ami a határidejéig nem készült el, automatikusan átkerül a következő napra, amíg el nem készül (látszik az eredeti határidő), és minden csúszott nappal egy szinttel fontosabb lesz.
- **Keresés és tömör nézet:** a felső sávban kereső (ékezet nélkül is talál) és tömör nézet kapcsoló, ami elrejti a részleteket (idő, prioritás), és alacsonyabb sorokkal több teendőt mutat egyszerre (a *Ma* fülön a személyenkénti összesítés nélkül).
- **Naptárba küldés:** az alkalom lapjáról egy teendő a telefon naptárába (pl. a Google Naptárba) tehető választott nappal, időponttal és emlékeztetővel (1 nappal / 1 órával előtte vagy egyéni). A dátumválasztókban a hét hétfővel kezdődik.
- **Prioritás:** 1-től 5-ig (1 = legfontosabb), színkóddal.
- **Csoportosítás és rendezés:** a *Ma* és a *Hét* nézetben a szűrők melletti ikonnal kategória, prioritás vagy időtartam szerint. Alapból kategóriánként (Teendő, Bevásárlás, Házimunka), azon belül a fontosabb, majd a rövidebb teendő van elöl. Ami kész, az minden más után, az „Elvégezve” részbe kerül.
- **Feladatok:** gyakoriság szerint csoportosítva, az egyszeri teendők külön, a lista elején (az elvégzettek összecsukva), vagy kategória szerint. Csoporton belül prioritás vagy határidő szerint rendezhető (határidőnél látszik a következő esedékesség). Bármely feladat lemásolható.
- **Kategóriák:** 🛒 Bevásárlás, 🧹 Házimunka és 📋 Teendő (az új feladat alapból Teendő). A korábbi Cél, Doktori, Altatás alatt és Egyéb feladatok Teendőként látszanak.
- **Automatikus tervezés:** a fejléc csillag ikonja a *Ma* nézetben a választott napot, a *Hét* nézetben a hetet tervezi meg. Az ismétlődő teendőket a helyükön hagyja, az egyszerieket későbbre tolja, ha egy napon a keretnél több lenne, és későbbi napokról előrehozza, ha marad szabad idő; a kiosztatlanokat ki is osztja. A keret alapból 3 óra/fő, a *Beállítások → Automatikus tervezés* részben állítható. A javaslatból bármi kivehető, és csak jóváhagyás után érvényes; az eredeti határidő látszik.
- **Receptek** (*Otthon* fül): név, adag, idő, hozzávalók soronként („50 dkg csirkemell”, „1 ek olaj”, „só”), elkészítés és forrás link. A recept lapja megmutatja, melyik hozzávaló van meg otthon a leltár szerint.
- **Leltár** (*Otthon* fül): mi van otthon és hol (hűtő, fagyasztó, kamra, gyógyszerek, lenti / fenti vésztartalék vagy saját hely), mennyi és mikor jár le. A lejárt és 30 napon belül lejáró tételek kiemelve; a mennyiség +/− gombbal állítható.
- **Heti menü** (*Otthon* fül): a hét napjaihoz receptek rendelhetők. A *Menü javaslat* az üres napokra a leltár alapján javasol (elöl, amihez több minden van otthon, ismétlés nélkül), a *Hiányzók a listára* a hiányzó hozzávalókat összevonva a Lidl (vagy választott üzlet) bevásárlólistájára teszi. Az *elkészült* pipa levonja a hozzávalókat a leltárból.
- **Hét:** naptári hét vagy a következő 7 nap, napokra bontva és lapozhatóan.
- **Terhelés:** személyenként az összes idő, a kész és a hátralévő idő percben. A kiosztatlan („Bárki”) teendőket egy gombbal kiegyenlítve lehet szétosztani.
- **Alkalmankénti átosztás:** egy ismétlődő teendő egyetlen alkalma átadható a másiknak (pl. „ma te főzöl”), a többi alkalom nem változik.
- **Kihagyás:** ha egy ismétlődő teendő egy alkalma nem releváns, az alkalom lapján kihagyható (és visszavonható). Áthúzva látszik, és nem számít a terhelésbe.
- **Ismétlődés:** egyszeri, bármikor, naponta, N naponta, hetente kiválasztott napokon (N hetente), hetente egyszer bármikor, havonta, és egyéni: minden N nap / hét / hónap / év (pl. vízszűrő csere évente, valami 3 havonta).
- **Bevásárlólista:** állandó lista, amit nem kell mindig újra beírni. A pipa azt jelenti, hogy megvan; amire szükség van, annál vedd ki a pipát a *Teljes lista* nézetben (vagy írd be a nevét, és érintsd meg a javaslatot). A boltban a *Venni kell* nézet csak a pipa nélkülieket mutatja, üzletre is szűrhető, és amit kipipálsz, azonnal eltűnik. Üzletek: Emag, Lidl, DM, Penny, Piac, Kávé, vagy saját; üzlet nélkül „Általános”. Új tétel mennyiséggel és mértékegységgel vehető fel (alapból 1 db).
- **Kategóriák a bevásárlólistán:** Zöldség, Gyümölcs, Kenyérféle, Tejtermék, Felvágott, Húsféle, Friss tészta, Fagyasztó, Kamra, Édesség, Háztartás/tisztálkodás, vagy saját. Felvételkor vagy a tételre koppintva adható meg. A lista üzlet vagy kategória szerint csoportosítható.
- **Bevásárlás feladat:** a *Bevásárlás* kategóriájú feladatnál kiválasztható az üzlet, és a feladat annak a venni való tételszámát mutatja (az alkalom lapján a tételeket is), a lista pedig a következő bevásárlás napját és felelősét.
- **Lista betöltése táblázatból:** CSV fájlból (pl. Google Táblázat), lásd [lent](#bevásárlólista-betöltése-táblázatból).
- **Kimutatás** (a felső sáv ikonjával): hetente ki mennyit végzett el (darab, idő), heti összevetés és az elmúlt hetek egyenlege. Az automatikus elosztás ezt beszámítja, így hosszabb távon is kiegyenlítődik a terhelés.
- **Biztonsági mentés:** olvasható JSON fájlba, ami újabb verzióba vagy újratelepítés után betölthető.

## Szinkron és biztonság

| | |
|---|---|
| Szállítás | TCP a helyi hálózaton (alapból a 47821-es port). Felderítés mDNS/NSD-vel (`_rmzhome._tcp`), tartalékként kézi IP-cím. |
| Párosítás | ECDH P-256 kulcscsere. Mindkét telefonon megjelenik egy 6 jegyű ellenőrző kód. A háztartás 256 bites kulcsa csak akkor kerül át, ha a meglévő telefonon jóváhagyták, és az új telefon is csak saját jóváhagyás után fogadja el. Közbeékelődő támadásnál a két kód eltér. |
| Titkosítás | Minden üzenet gzip + AES-256-GCM. A hitelesített adat tartalmazza az irányt és a háztartás azonosítóját, így rossz kulccsal semmi nem olvasható és semmi nem íródik. |
| Ütközések | Rekordonkénti verzióvektor és hibrid logikai óra. Ha ugyanazt a bejegyzést mindkét telefonon egymástól függetlenül módosították, mindkettőn figyelmeztetés jelenik meg, és bármelyiken feloldható (két egyidejű feloldás közül az előbbi számít). Egyébként a későbbi módosítás nyer. A visszajátszott régi üzenet ártalmatlan, mert az összefésülés idempotens. |
| Kulcstárolás | Android Keystore-ral titkosítva. Felhőmentés és eszközátvitel kikapcsolva. |
| Háttér | Előtérszolgáltatás (`connectedDevice`, alacsony prioritású értesítéssel), így a másik telefon akkor is eléri, ha az alkalmazás zárva van. Kikapcsolható. Módosítás után ~1,5 másodperccel szinkronizál, és 10 percenként is. |
| Tartalék | Titkosított exportfájl (`.rmzhome`), ami bármilyen csatornán (pl. Signalon) átküldhető. Csak párosított telefon tudja megnyitni. |
| Mentés | Olvasható JSON (`Beállítások → Biztonsági mentés`) a receptekkel, a leltárral és a menüvel együtt, nem titkosított. Betöltéskor összefésül, így az azóta történt módosítások nem vesznek el. Új telefonon az első képernyőn „Visszaállítás mentésből”. |

## Verziók közötti kompatibilitás

- Minden új mezőnek van alapértéke, ezért az új verzió beolvassa a régiek adatfájlját, mentését és szinkronüzenetét.
- Az ismeretlen mezőket és értékeket az alkalmazás átugorja, így egy újabb verzió mentése is betölthető (a csak ott létező részek nélkül), és eltérő verziójú telefonok is szinkronizálnak. A régebbi verziójú telefonon végzett módosításoknál nincs ütközésfigyelés, ott a későbbi nyer. Az 1.2.0 előtti verzió az új kategóriákat (Doktori, Altatás alatt) házimunkának látja, a kihagyott alkalmat pedig nyitottnak; ettől az újabb telefonon nem változnak. Az évenkénti (egyéni) ismétlődést az 1.3.0 előtti verzió „12 havonta” szabályként látja, ugyanazokon a napokon. Az 1.4.0 előtti verzió a Bevásárlás feladat üzletét nem ismeri (ott a teljes lista tételszáma látszik), és a nem elvégzett egyszeri teendőt nem hozza át, de az újabb telefon által áthozott határidőt látja.
- Az 1.6.0 előtti verzió a recepteket, a leltárt és a menüt nem ismeri (ott nem látszanak, és a szinkron nem törli őket), a Teendő kategóriát „Egyéb”-ként látja.
- Az 1.7.0 előtti verzió az áthozott teendő prioritását nem növeli. Ha a két telefon szinkron nélkül, eltérő verzióval hozza át ugyanazt a teendőt, az ütközésként jelenhet meg, ezért érdemes mindkettőt frissíteni.
- **Az 1.5.1-re mindkét telefont frissítsd, mielőtt az állandó bevásárlólistát használjátok.** A régebbi verzióban a kipipált tételek „Megvett”-ként látszanak, és az ottani *Törlés* gomb az állandó lista összes kipipált tételét törölné (szinkron után mindkét telefonon). A kategóriát a régebbi verzió nem ismeri, az ott módosított tételről lekerül.
- Frissítés utáni első indításkor az alkalmazás másolatot készít a régi adatfájlról (`home.v<verzió>.bak.json`), az olvashatatlan adatfájlt pedig félreteszi (`home.broken-<idő>.json`), és nem írja felül.
- Szabály a fejlesztéshez: új mező csak alapértékkel kerülhet be, meglévő mezőt nem szabad átnevezni vagy más jelentéssel használni, és a `Backup.VERSION` csak akkor nő, ha a régi olvasó már nem értené a mentést.

Korlát: a szinkronhoz mindkét telefonnak ugyanazon a hálózaton kell lennie. Ami közben változik, azt a telefonok a következő találkozáskor fésülik össze, adatvesztés nélkül.

## Első használat

1. **Első telefon:** add meg a neveket → *Létrehozás* (ha kéred, példa feladatokkal).
2. **Második telefon** (ugyanazon a Wi-Fi-n): az első telefonon *Beállítások → Új telefon párosítása*, a másodikon *Csatlakozás egy meglévő telefonhoz*, majd válaszd ki az első telefont.
3. Ellenőrizd, hogy a két kód egyezik, és mindkét telefonon nyomd meg az *Egyezik* gombot. Utána válaszd ki a saját nevedet.

### Bevásárlólista betöltése táblázatból

*Beállítások → Bevásárlólista betöltése táblázatból → CSV betöltése.* Elég az egyik telefonon, a másikra szinkronizálódik. Az első sor a fejléc:

```csv
pipa,mennyiség,mértékegység,tétel,kategória,üzlet
TRUE,1,l,tej,Tejtermék,Lidl
FALSE,2,kg,alma,Gyümölcs,Piac
```

- A `pipa` TRUE / IGAZ, ha megvan; üresen vagy FALSE értékkel a tétel venni való.
- Csak a `tétel` oszlop kötelező, a sorrend tetszőleges. A mennyiség lehet „1 cs” alakú vagy szöveg („kis adag”) is. Az ismeretlen üzlet létrejön, üzlet nélkül a tétel az „Általános” csoportba kerül.
- A már meglévő (azonos nevű és üzletű) tétel nem változik, így a betöltés megismételhető.

A naptárba küldéshez az alkalmazás az első használatkor naptár-hozzáférést kér (enélkül a Naptár alkalmazás nyílik meg kitöltve). Android 13 vagy újabb rendszeren az alkalmazás értesítési engedélyt kér (ehhez kell a háttérszinkron értesítése), Android 17-től pedig helyi hálózati engedélyt is. Agresszív akkumulátor-kímélő gyártói beállításoknál (pl. Xiaomi, Samsung) érdemes kivenni az alkalmazást az optimalizálásból.

## Build

Követelmények: JDK 17+ (25-tel tesztelve), Android SDK `platforms;android-37.2`, `build-tools;37.0.0`.

```bash
./gradlew :app:testDebugUnitTest   # modell-, kripto-, TCP szinkron- és Robolectric UI tesztek
./gradlew :app:assembleRelease     # app/build/outputs/apk/release/app-release.apk
```

### Aláírás

A release APK az alkalmazás saját kulcsával van aláírva (az 1.2.0-tól), így közvetlenül telepíthető. **Frissítéskor ugyanazzal a kulccsal aláírt APK kell**, különben az Android nem engedi felülírni a telepített appot, és csak törlés + újratelepítés marad (az adatok a *Biztonsági mentés* fájlból visszaállíthatók).

- A kulcs a `signing/` mappában van (`release.jks` + `signing.properties` a jelszavakkal). Ez a mappa nincs gitben: **készíts róla mentést** a repón kívülre (pl. jelszókezelő vagy felhő).
- Kulcs nélkül a `assembleRelease` helyben hibával leáll, hogy véletlenül se készüljön más kulccsal aláírt APK. CI-ban (`CI=true`) a debug kulccsal ír alá, mert ott csak a build ellenőrzése a cél; azt az APK-t ne telepítsd.
- Az 1.0.0 és az 1.1.0 egy azóta elveszett debug kulccsal készült, ezért azokról az 1.2.0-ra egyszer törléssel és mentésből visszaállítással lehet áttérni.

## Felépítés

- `model/` – tiszta Kotlin:
  - `Models`: rekordok, időbélyeg és verzióvektor
  - `Merge`: CRDT összefésülés, ütközésfelismerés és hibrid óra
  - `Conflicts`: a feloldatlan ütközések listája
  - `Planner`: alkalmak, összesítés, elosztás, csoportosítás és kimutatás (`Stats`)
  - `Backup`: olvasható, verziózott mentés
  - `HomeStore`: szálbiztos állapot és műveletek
  - `Format`: magyar szövegek
  - `Search`: ékezetfüggetlen keresés
  - `ShopCsv`: bevásárlólista beolvasása CSV táblázatból
  - `CalendarPlan`: a naptárba küldendő esemény (nap, időpont, emlékeztető)
- `sync/` – tiszta Kotlin:
  - `Crypto`: AES-GCM, ECDH, HKDF
  - `SyncEngine`: keretezés, szinkron, párosítás és exportfájl
  - `SyncController`: a felület felé látható felület
- `data/` – Android:
  - `LanSync`: szerver, NSD és ütemezés
  - `SyncService`: előtérszolgáltatás és indítás bootoláskor
  - `Config`: helyi beállítások és Keystore
  - `CalendarExport`: esemény és emlékeztető a telefon naptárába
- `ui/` – Jetpack Compose képernyők
