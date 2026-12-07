# PRD – rmz-home-todo

Android alkalmazás egy háztartás (jellemzően két ember, két telefon) közös teendőinek, céljainak és bevásárlólistájának kezelésére.

## Követelmények

| ID | Követelmény |
|----|-------------|
| R1 | Feladatok (házimunka, bevásárlás, cél, doktori, altatás alatt, egyéb) létrehozása, szerkesztése, törlése: cím, kategória, felelős (vagy „Bárki”), becsült idő percben, megjegyzés. |
| R2 | Ismétlődés: egyszeri (határidővel), bármikor (határidő nélkül), naponta, N naponta, hetente megadott napokon (N hetente), hetente egyszer bármikor, havonta adott napon (N havonta), egyéni (R27). |
| R3 | „Ma” nézet: a mai, a lejárt egyszeri és az e heti „bármikor” teendők; személyenként szűrhető. |
| R4 | „Hét” nézet: naptári hét vagy a következő 7 nap, napokra bontva, lapozható. |
| R5 | Összesítés személyenként (és „Bárki”): összes idő, elvégzett idő, hátralévő idő, darabszám – a napra és a hétre. |
| R6 | Egy érintéssel késznek jelölhető (és visszavonható) bármely alkalom, ismétlődőknél alkalmanként. Rögzíti, ki végezte el. |
| R7 | Egy-egy alkalom átosztható másik személyre a feladat többi alkalmának módosítása nélkül; automatikus elosztás a heti kiosztatlan teendőkre a terhelés kiegyenlítésével. |
| R8 | Bevásárlólista: gyors felvétel mennyiséggel („2 kg alma”), kipipálás, megvettek törlése, korábbi tételek javaslatként (a legutóbbi mennyiséggel). |
| R9 | Bevásárlás és feladatok összekötése: a bevásárlás kategóriájú feladatok mutatják a nyitott tételek számát, a lista mutatja a következő bevásárlás időpontját és felelősét. |
| R10 | Több telefon szinkronja szerver nélkül, a helyi hálózaton: automatikus felderítés (mDNS/NSD), kézi IP-cím megadás tartalékként. |
| R11 | Párosítás: ECDH (P-256) kulcscsere, mindkét telefonon megjelenő 6 jegyű ellenőrző kód; a háztartás kulcsa csak a meglévő telefonon történt jóváhagyás után kerül át. |
| R12 | Minden szinkron forgalom AES-256-GCM-mel titkosított és hitelesített, irányonként külön hitelesített adattal; rossz kulccsal semmi nem olvasható és semmi nem íródik. |
| R13 | Összefésülés: rekordonként a később készült verzió nyer (hibrid logikai óra + eszköz-azonosító), kivéve az R19 szerinti ütközést; az összefésülés kommutatív és idempotens, a törlés sírkővel szinkronizálódik. |
| R14 | Háttérszinkron előtérszolgáltatással (kikapcsolható), helyi módosítás után néhány másodpercen belül, és indításkor. |
| R15 | Tartalék szinkron: titkosított exportfájl, amely bármilyen csatornán (Signal, WhatsApp) átküldhető és a másik telefonon importálható. |
| R16 | A háztartás kulcsa az Android Keystore-ral védve tárolódik; az alkalmazás adatai nem kerülnek automatikus felhőmentésbe. |
| R17 | Feladat létrehozható egy meglévő másolásával (a szerkesztőből vagy az alkalom lapjáról); a másolat független, az elvégzések nem másolódnak. A feladatlista alapból gyakoriság szerint csoportosít (naponta, néhány naponta, hetente adott napokon, hetente egyszer, havonta, évente vagy ritkábban, bármikor), az egyszeri teendők külön csoportban, az elvégzett egyszeriek összecsukva; kategória szerinti nézet is választható. |
| R18 | Minden feladatnak prioritása van 1-től 5-ig (1 = legfontosabb, 5 = legkevésbé fontos, alapból 3). A listák napon belül prioritás szerint rendeznek, a prioritás színkóddal látszik. |
| R19 | Szinkronütközés: ha ugyanazt a bejegyzést a két telefonon egymástól függetlenül, eltérő tartalommal módosították (rekordonkénti verzióvektor), mindkét telefonon figyelmeztetés jelenik meg a két változattal. Bármelyik telefonon feloldható a megtartandó változat kiválasztásával; a feloldás szinkron után mindenhol érvényes, és ha mindkét telefonon feloldják, a korábbi döntés számít. Azonos tartalmú egyidejű módosítás (pl. mindketten kipipálják) nem ütközés. |
| R20 | Az elvégzések megmaradnak (a feladat címének és idejének pillanatképével, így törlés vagy módosítás után is), és utólag javítható, ki végezte el. Kimutatás hetente személyenként (darab, idő), heti összevetés és az elmúlt lezárt hetek egyenlege. Az automatikus elosztás beszámítja a beállítható számú (0/2/4/8) lezárt hét többletmunkáját. |
| R21 | Bevásárlólistán a mennyiség kötelező, pozitív szám; mértékegység választható (alapból darab). |
| R22 | Üzletek (alapból: Emag, Lidl, DM, Penny, Piac, Kávé), újak felvehetők, átnevezhetők, törölhetők. A tétel beírása után egyetlen érintéssel abba az üzletbe kerül; üzlet nélkül az „Általános” csoportba. A lista üzletenként csoportosít. |
| R23 | Olvasható (JSON) biztonsági mentés és betöltés, új telefonon visszaállítás mentésből. Visszafelé kompatibilitás: minden verzió beolvassa a korábbiak adatát és mentését; újabb verzió mentéséből az ismeretlen részek kimaradnak; eltérő verziójú telefonok is szinkronizálnak. Frissítéskor az alkalmazás másolatot készít a régi adatfájlról, olvashatatlan adatfájlt pedig félretesz, nem ír felül. |
| R24 | Ismétlődő feladat egy-egy alkalma kihagyható, ha nem releváns (és a kihagyás visszavonható); a feladat többi alkalma nem változik. A kihagyott alkalom áthúzva, „Kihagyva” jelöléssel látszik, és nem számít a terhelésbe, az elosztásba és a határidőbe. Egyszeri és határidő nélküli feladatnál nincs kihagyás. |
| R25 | A feladatlista csoportokon belül választhatóan prioritás (alapból), ABC (magyar ábécé szerint) vagy határidő szerint rendez; a választás megmarad. Határidő: egyszerinél a nap, ismétlődőnél a következő nem kész és nem kihagyott alkalom, heti 1×-nél az esedékes hét vasárnapja; a határidő nélküliek a végén. Határidő szerinti rendezésnél minden feladatnál látszik a következő esedékesség. |
| R26 | A kategória ikonja minden feladatnál látszik, a házimunkánál is (🧹). Kategóriák: 🧹 Házimunka, 🛒 Bevásárlás, 🎯 Cél, 🎓 Doktori, 🌙 Altatás alatt (amit egy-egy altatás alatt el lehet végezni), 📌 Egyéb. |
| R27 | Egyéni ismétlődés: minden N nap, hét, hónap vagy év (pl. vízszűrő csere évente, valami 3 havonta), a megadott első alkalomtól számítva, annak napján (hétnél a hét napján, hónapnál és évnél a hónap napján; ha az a hónapban nincs, a hónap utolsó napján). A szerkesztő mutatja az eredményt („Évente, dec. 7.”, „3 havonta, 7. napon”). Az évenkénti feladatok külön csoportban („Évente vagy ritkábban”) látszanak, és egyéniként nyílnak meg újra; a többi egyéni szabály a megfelelő meglévő típusként tárolódik és nyílik meg. A régebbi verzió ugyanazokat a napokat látja (az év 12 hónapként tárolódik). |
