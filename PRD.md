# PRD – rmz-home-todo

Android alkalmazás egy háztartás (jellemzően két ember, két telefon) közös teendőinek, céljainak és bevásárlólistájának kezelésére.

## Követelmények

| ID | Követelmény |
|----|-------------|
| R1 | Feladatok (házimunka, bevásárlás, cél, egyéb) létrehozása, szerkesztése, törlése: cím, kategória, felelős (vagy „Bárki”), becsült idő percben, megjegyzés. |
| R2 | Ismétlődés: egyszeri (határidővel), bármikor (határidő nélkül), naponta, N naponta, hetente megadott napokon (N hetente), hetente egyszer bármikor, havonta adott napon (N havonta). |
| R3 | „Ma” nézet: a mai, a lejárt egyszeri és az e heti „bármikor” teendők; személyenként szűrhető. |
| R4 | „Hét” nézet: naptári hét vagy a következő 7 nap, napokra bontva, lapozható. |
| R5 | Összesítés személyenként (és „Bárki”): összes idő, elvégzett idő, hátralévő idő, darabszám – a napra és a hétre. |
| R6 | Egy érintéssel késznek jelölhető (és visszavonható) bármely alkalom, ismétlődőknél alkalmanként. Rögzíti, ki végezte el. |
| R7 | Egy-egy alkalom átosztható másik személyre a feladat többi alkalmának módosítása nélkül; automatikus elosztás a heti kiosztatlan teendőkre a terhelés kiegyenlítésével. |
| R8 | Bevásárlólista: gyors felvétel mennyiséggel („2 kg alma”), kipipálás, megvettek törlése, korábbi tételek javaslatként. |
| R9 | Bevásárlás és feladatok összekötése: a bevásárlás kategóriájú feladatok mutatják a nyitott tételek számát, a lista mutatja a következő bevásárlás időpontját és felelősét. |
| R10 | Több telefon szinkronja szerver nélkül, a helyi hálózaton: automatikus felderítés (mDNS/NSD), kézi IP-cím megadás tartalékként. |
| R11 | Párosítás: ECDH (P-256) kulcscsere, mindkét telefonon megjelenő 6 jegyű ellenőrző kód; a háztartás kulcsa csak a meglévő telefonon történt jóváhagyás után kerül át. |
| R12 | Minden szinkron forgalom AES-256-GCM-mel titkosított és hitelesített, irányonként külön hitelesített adattal; rossz kulccsal semmi nem olvasható és semmi nem íródik. |
| R13 | Ütközéskezelés: rekordonkénti last-writer-wins (hibrid logikai óra + eszköz-azonosító); az összefésülés kommutatív, asszociatív és idempotens, a törlés sírkővel szinkronizálódik. |
| R14 | Háttérszinkron előtérszolgáltatással (kikapcsolható), helyi módosítás után néhány másodpercen belül, és indításkor. |
| R15 | Tartalék szinkron: titkosított exportfájl, amely bármilyen csatornán (Signal, WhatsApp) átküldhető és a másik telefonon importálható. |
| R16 | A háztartás kulcsa az Android Keystore-ral védve tárolódik; az alkalmazás adatai nem kerülnek automatikus felhőmentésbe. |
