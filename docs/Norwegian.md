**[English README](../README.md)**

# AI-bistand

Dette prosjektet er laget med hjelp fra AI-verktøy (Cursor). Forfatteren har en
nevrologisk tilstand knyttet til dyskalkuli som gjør programmering vanskeligere
på en måte som ligner hvordan dyskalkuli gjør matematikk vanskeligere. AI ble
brukt til å omsette designidéer til fungerende kode og dokumentasjon.
Forfatteren har likevel valgt produktreglene, gjennomgått arbeidet og styrt
testen.

# Testere ønskes

Vi trenger folk som prøver Navi på **ekte enheter** — bilskjermer, nettbrett og
telefoner. Referansesjekker så langt: Samsung Galaxy Tab S6 Lite (**SM-P613**) og
Google Pixel 9a (**tegu**, kamerahull / API 36+). Biler og andre formater
oppfører seg fortsatt annerledes for GPS, kart, GPU og layout. Sjekkliste:
[`real-hardware-testing.md`](real-hardware-testing.md).
Resultater på enhet og emulator:
[`android-test-results.md`](android-test-results.md).

**Installer fra F-Droid (anbefalt for de fleste).** Navi ligger på F-Droid som
**`no.navi.app`** — se [F-Droid](#f-droid). Bruk den når du vil ha
oppdateringer via F-Droid-klienten.

**Installer den signerte release-APK-en (sideload / testere).** Last ned og
sideloade
[`navi-release.apk`](https://github.com/Supermagnum/Navi/releases/download/v0.5.17-beta/navi-release.apk)
fra
[v0.5.17-beta GitHub Release](https://github.com/Supermagnum/Navi/releases/tag/v0.5.17-beta)
— en **riktig signert, installerbar release-APK** (upload-nøkkel; ikke
debug-bygget). Gjeldende sideload: **0.5.17-beta** (`versionName` 0.5.17-beta,
`versionCode` 52; matcher `app/build.gradle.kts`). F-Droid-klientens foreslåtte
versjon kan ligge bak — se [F-Droid](#f-droid). Siste testerfiler:
[GitHub Releases](https://github.com/Supermagnum/Navi/releases/latest).
Android validerer
APK-signeringen ved installasjon; de separate GPG-filene
([`SHA256SUMS`](https://github.com/Supermagnum/Navi/releases/download/v0.5.17-beta/SHA256SUMS),
[`SHA256SUMS.asc`](https://github.com/Supermagnum/Navi/releases/download/v0.5.17-beta/SHA256SUMS.asc))
er valgfri proveniens — ikke erstatning for APK-signering. Installasjon:
[Installer en forhåndsbygd APK](#installer-en-forhåndsbygd-apk).

**Oversettere ønskes.** UI-språkpakker er spesifisert, men ikke levert (bare
engelsk i menyene i dag). Fyll eller gjennomgå arbeidstabellen og følg
spesifikasjonen:
[`plugins/i18n-translation-spec.md`](plugins/i18n-translation-spec.md)
(katalog: [`plugins/translations.csv`](plugins/translations.csv);
ord/frasesammenheng:
[`plugins/translations-context.md`](plugins/translations-context.md)).
Engelsk-kolonnen lister land/regioner i overskriften; dialektkolonner følger
`land, - område, - dialekt` (se spesifikasjonen). Ikke innfør en språkbryter
før den pluginen finnes.

**Hvordan bidra:** testere, dokumentasjon, oversettelser og kode starter i
[`CONTRIBUTING.md`](CONTRIBUTING.md) (engelsk). Den siden forklarer hvordan du
**forker repoet og jobber på `dev`** (ikke `main`), grunnleggende GitHub-bruk
(klone din fork, synke med upstream, åpne pull request mot `dev`),
plugin-isolasjon, fuzzing-krav, testresultater i PR, og hva slags hjelp som er
nyttig. Testere kan følge sjekklisten over og åpne et issue; du trenger ikke
skrive kode.

## Innhold

1. [Hva dette er](#hva-dette-er)
2. [Støtt Navi](#støtt-navi)
3. [F-Droid](#f-droid)
4. [Funksjoner](#funksjoner)
   - [Hva du må laste ned](#hva-du-må-laste-ned)
   - [MWM-kart og PBF-reserve](#mwm-kart-og-pbf-reserve)
   - [Indeksering (bakgrunn etter nedlasting)](#indeksering-bakgrunn-etter-nedlasting)
   - [Når du forlater en nedlastet region](#når-du-forlater-en-nedlastet-region)
   - [Slik bruker du](#slik-bruker-du)
   - [Slik fungerer funksjonene](#slik-fungerer-funksjonene)
5. [Innstillinger](#innstillinger)
6. [Pauseteller vs tur-ETA](#pauseteller-vs-tur-eta)
7. [Ruting og sikkerhet](#ruting-og-sikkerhet)
8. [Minimum maskinvare og lagring](#minimum-maskinvare-og-lagring)
9. [Skjermbilder](#skjermbilder)
10. [Dokumenter](#dokumenter)
11. [Plugins](#plugins)
    - [Ikoner (hvor de ligger)](#ikoner-hvor-de-ligger)
12. [Kodestandarder og bidrag](#kodestandarder-og-bidrag)
    - [Bidragsguide](#bidragsguide)
13. [Bygge og installere](#bygge-og-installere)
    - [F-Droid](#f-droid)
    - [Installer en forhåndsbygd APK](#installer-en-forhåndsbygd-apk)
    - [Utgivelsesbygg (APK / AAB)](#utgivelsesbygg-apk--aab)
14. [Hvor kartdataene kommer fra](#hvor-kartdataene-kommer-fra)
15. [Kjente problemer](#kjente-problemer)
16. [TODO](#todo)

Mer detalj ligger i lenkede dokumenter (arkitektur, lastebilhvile, kartstiler,
feilsøking osv.). For å bidra, start med
[`CONTRIBUTING.md`](CONTRIBUTING.md) (engelsk): fork fra **`dev`**,
GitHub-grunnlag, hva du kan jobbe med, og
[Bidragsguide](#bidragsguide) (plugin-isolasjon, fuzzing og testresultater i PR).

# Hva dette er

**Navi** er en navigasjonsapp som er laget for **å fungere uten nett** når
kartfilene først er lastet ned. Du laster ned kartdata én gang, og planlegger
deretter ruter på enheten uten å trenge internett for hver tur.

Den kan:

- Planlegge ruter for bil, sykkel, elsykkel, fottur, motorsykkel, lastebil og bobil
- Foretrekke veier som bruker mindre energi når **økomodus** er på (bakker teller)
- Foreslå rastestopp og overnatting på lengre turer
- Respektere lastebilers kjøre-/hviletidsregler der den kjenner landets regler
- Vise et enkelt kart med rute, svinger og stedsnavn
- Valgfrie høyde**kurver** og **bakkeskygge** fra Mapterhorn-terreng (uavhengige brytere)

På gjeldende produktbygg kommer både kartbildet og ruting fra nedlastede
**CoMaps / MWM**-blader. Geofabrik `.osm.pbf` er reservestien når MWM-kart
ikke kan hentes. Klassisk MapLibre / Protomaps ligger fortsatt i treet for
den reserven og for eldre bygg.

Lisens: se `LICENSE` (GPL-3.0-or-later med mindre annet er angitt). Mange små
ikoner kommer fra Navit (**GPL v2**); se [`icons.md`](icons.md).

# Støtt Navi

Navi er fri programvare med åpen kildekode, utviklet uavhengig. Om du vil støtte
utviklingen, er donasjoner velkomne via bankoverføring:

- **IBAN:** NO02 1802 0334 084
- **BIC/SWIFT:** SHEDNO22

Skriv «Navi donation» som betalingsreferanse/melding, så det er tydelig på
kontoutskriften.

Dette er helt valgfri støtte, ikke en betalingsmur — Navi er og forblir gratis.

# F-Droid

Navi ligger på hovedindeksen til F-Droid som pakke **`no.navi.app`**.

- Pakkeside: [https://f-droid.org/packages/no.navi.app/](https://f-droid.org/packages/no.navi.app/)
  (samme app: [en-locale](https://f-droid.org/en/packages/no.navi.app/))
- Byggemetadata:
  [fdroiddata `no.navi.app.yml`](https://gitlab.com/fdroid/fdroiddata/-/blob/master/metadata/no.navi.app.yml)
- Reproduserbarhet:
  [verification.f-droid.org](https://verification.f-droid.org/packages/no.navi.app/)

Bruk F-Droid-klienten når du kan. **Foreslått** versjon på pakkesiden kan
ligge bak GitHub-sideload: ved siste sjekk (2026-12-24) foreslo
F-Droid-indeksen **0.5.13-beta** (`versionCode` **48**), mens
`app/build.gradle.kts` på `main` er **0.5.17-beta** (`versionCode`
**52**). GitHub Release-sideloaden
[`navi-release.apk`](https://github.com/Supermagnum/Navi/releases/download/v0.5.17-beta/navi-release.apk)
matcher den versjonen. Sideload-steg:
[Installer en forhåndsbygd APK](#installer-en-forhåndsbygd-apk).

# Funksjoner

| Funksjon | På vanlig norsk | Status |
|---|---|---|
| **Reisemåter** | Velg bil, sykkel, elsykkel, fottur, motorsykkel, lastebil eller bobil. | Ferdig |
| **Kjøretøystørrelse** | Lagre høyde/bredde/lengde/vektgrenser så ruten unngår veier som er for trange. | Ferdig |
| **Elsykkel-data** | Batteristørrelse, motormoment og hjulstørrelse hjelper til å anslå batteribruk og bratte bakker. Live kabel-telemetri er planlagt senere. | Ferdig (planlegging); live data senere |
| **Unngåelser** | Du kan be om å unngå motorvei, bom eller ferge. Motorvei her betyr OSM `highway=motorway` / `motorway_link`, `motorroad=yes` / `expressway=yes`, eller tofelts enveiskjørt veg med `maxspeed>=90` — ikke all E-veg eller by-innfart. | Ferdig |
| **Offisielle løyper** | For fottur/sykling kan du valgfritt foretrekke merkede langturer (av som standard). Vanlige stier fungerer fortsatt hvis merket løype har hull. | Ferdig |
| **Sykkel-underlag** | Sykkel / elsykkel i Kjøre-innstillinger: **Road / Gravel / MTB**. Uegnede OSM-underlag og stier hard-filtreres etter at grafen er lastet (bygger ikke pakker på nytt). Standard er Gravel (trekking). | Ferdig |
| **Motor-underlagspreferanse** | Bil, lastebil, bobil og motorsykkel: myk preferanse for gode kjørbare underlag (`surface` / `tracktype`) på snap-punkter og langs ruten; utaggede `highway=track` behandles forsiktig. Kun intern kostnad — ingen varsler i UI. Standard **Car**; **Offroad** / 4×4 slakker vektingen (config; ingen bryter i Kjøre-menyen ennå). | Ferdig |
| **Grunnkart-POI-ikoner** | På gjeldende MWM-kart tegner CoMaps-stilsymboler fasiliteter. På PBF- / MapLibre-reserven bruker frakoblede Protomaps-fasilitetsikoner (drivstoff, sykehus, alkoholutsalg, sykkel/reparasjon og resten av tillatelseslisten) egne sprites. Liste: [`poi-icon-whitelist.md`](poi-icon-whitelist.md). | Ferdig |
| **Kart dag og natt** | Trykk toppstripen: **Map day and night**. Standard er **Automatic by sunrise and sunset at the current position** (CoMaps dag/natt ved GPS-fiks; lokale timer 07–17 teller som dag uten fiks). **Follow system setting** er valgfritt og speiler Androids nattmodus. Dette bytter MWM-kartstilen. Menyene forblir på lys app-chrome. | Ferdig |
| **Topphøyder** | Navngitte fjelltopper viser OSM-høyde på etiketten (meter, eller fot i US-enhetsprofilen — UK forblir meter, samme som HUD-høyde). | Ferdig |
| **Isbreomriss** | Is-polygoner får en blågrønn stiplet kant så de synes mot blek fyll (samme strek som naturreservat, annen farge). | Ferdig |
| **Høydekurver** | Valgfrie brune isolinjer fra samme Mapterhorn-DEM som bakkeskygge (ikke OSM-konturvektorer). Uavhengig av **3D**. Avstand følger Kartverkets kartserier (ekvidistanse / tellekurve 5×). Tellekurver merkes med høyde (meter, eller fot i US-enhetsprofilen). Trenger DEM: nettfliser, eller **Download terrain DEM** frakoblet. Av som standard. Detalj: [`map-styles.md`](map-styles.md#elevation-contour-lines-opt-in-independent-of-hillshade). | Ferdig |
| **3D-bakkeskygge** | Valgfri skyggelegging fra Mapterhorn-DEM. Uavhengig av høydekurver — én, begge eller ingen. Frakoblet trenger **Download terrain DEM**. | Ferdig |
| **Økoruting** | Foretrekk ruter som bruker mindre energi ved å ta hensyn til bakker. Et lite bladikon vises når øko er på. | Ferdig |
| **Frakoblet planlegging** | Last ned en region én gang, planlegg og se ruten på enheten. | Ferdig |
| **Langtur** | Valgfritt under Kjøre-innstillinger (av som standard). Med Fra/Til satt anslår Navi hvilke Geofabrik-regioner korridoren trenger (adjacensgraf; nettbasert BRouter primært / OpenRouteService som reserve for den foreløpige polylinjen), køer pakkenedlasting bare på **Wi‑Fi/Ethernet**, og kan lagre de pakkene på et flyttbart volum. Stedsindeks og Tools-nedlastinger blir på intern lagring. Frakoblet planlegging bruker deretter flerregionspakker med myke pauser / overnatting på flerdagers etapper. Personverntekst vises i innstillingene når funksjonen er på. | Ferdig |
| **Indeksering** | På gjeldende MWM-sti er det **ingen** bakgrunnskonvertering etter **Download region**. Indeksering kjører fortsatt på **PBF-reserven**: etter Geofabrik-uttrekk eller klassisk pakkeinstallasjon bygger en bakgrunnsjobb stedsindeks og rutingpakker. Se [MWM-kart og PBF-reserve](#mwm-kart-og-pbf-reserve). | Ferdig |
| **Stedssøk** | Søk steder og sett Fra / Via / Til. Mens stedsindeksen fortsatt er tom/bygges, viser søket en byggehint (koordinater og karttrykk fungerer fortsatt). | Ferdig |
| **Flere via-punkter** | Inntil **4** mellomstopp for bil / lastebil / sykkel (og fot-waypoints). Via-chipen viser **Via (n/4)**; hvert valg **legger til** et stopp og tømmer søkefeltet. Liste med **Remove** / **Clear all**. Omvei-replan beholder gjenværende via. | Ferdig |
| **Bruk GPS** | Fyll Fra / Via / Til fra live-posisjon: koordinater kommer med en gang, deretter eventuelt oppgradering til veiknavn i nærheten. Feltet er chipen som var aktiv da du trykket — ikke den som er valgt etter at oppslaget er ferdig. GPS som Via oppgraderer siste via på stedet (dupliserer ikke). | Ferdig |
| **Kartmerke og lagrede steder** | Hold på kartet ~4 s for å merke et punkt; sett Fra / **Add as Via** / Til eller lagre et navngitt sted (skilt fra Lagrede ruter). Via legges til til taket på 4. | Ferdig |
| **Avvik / omberegning** | Vedvarende avvik viser **Off route**; motorprofiler omplanlegger automatisk fra live posisjon; fottur spør først. | Ferdig |
| **Avbryt planlegging** | Mens **Planning route…** eller **Recalculating route…** vises, stopper **Cancel** den pågående native-planen. Avbrutt omberegning beholder opprinnelig rute. | Ferdig |
| **Pauser og hvile** | Påminner når pause er «forfalt» og kan foreslå stopp. Bil bruker timer mellom pauser; fottur/sykling bruker rasteavstander; lastebil bruker juridiske kjøretidsregler der de er kjent. | Ferdig |
| **Kjørefelt** | Topp: høyde (tilpasset kamerahull; meter, eller fot i US-enhetsprofilen). Bunn: zoom, live GPS-fart, skiltet fartsgrense når kjent, pauseteller, tur-ETA, veinavn, økoblad. Fart og avstand følger **enheter**. Fartslinjen bruker feilfarge ved overskridelse (kun visning — ikke taleskjenning). | Ferdig |
| **Enheter** | Kjøreinnstillinger: **Metric** (km, km/t), **US** (ft / mi, mph, høyde i fot), eller **UK** (yd deretter mi, mph, høyde i meter). Første installasjon utledes én gang fra SIM/nettverksland (GB → UK, US/LR/MM → US, ellers metrisk; emulatorer forblir metriske). Brikkene overstyrer alltid. | Ferdig |
| **GPS-følge** | Kartet følger deg som standard. Panorer bort, trykk deretter **Recenter**. | Ferdig |
| **Kartrotasjon** | Nord opp, kompass eller kjøreretning. | Ferdig |
| **Bevegelige ikoner** | Kan tegne nærliggende spormarkører på kartet. Live radiomating er ikke innebygd ennå. | Delvis |
| **Sesongstengte veier** | OSM `motor_vehicle:conditional` / `access:conditional` hard-filtreres mot planlagt avreisetid (Car/Truck; Hiking/Bicycle ikke). Rent OSM-tag-drevet. **v1:** flerdagersturer som krysser sesonggrense vurderes bare ved avreiseøyeblikket. | Ferdig |
| **Norske vegskiltvarsler** | Vendoret `NO:`-katalog for tilnærmingsikoner i Norge; eksplisitte OSM `traffic_sign` / `hazard`-tagger. Samme 750 / 150 / 25 m-faser som svinginstruksjoner. Se [`road-signs.md`](road-signs.md). | Ferdig |
| **Look forward / Se fremover** | Uten planlagt rute ser GPS-posisjon + heading **300 m** fremover (±60°) etter katalogskilt, fartshumper (`NO:109`), barnefasiliteter (generisk **142**), opt-in fartskamera og kommende skiltet fartsgrense fra eksisterende veinavn-/cellegraf — samme tilnærmingsboks (750 / 150 / 25 m) og jurisdiksjonsregler som rute-korridoren. Kompakte punkter lastes én gang per region. Detaljer: [`road-signs.md`](road-signs.md). | Ferdig |
| **Barnefasiliteter i nærheten** | Når ingen tagget barn-/skolevarselskilt er aktivt, gir skoler, barnehager og lekeplasser fortsatt et generisk **142 Barn**-tilnærmingsvarsel (nærmeste anlegg; tagget `NO:142` går foran). **Med planlagt rute:** innen **200 m** fra korridoren. **Uten rute:** dekkes av **Look forward** (300 m kjegle). Detaljer: [`road-signs.md`](road-signs.md). | Ferdig |
| **Fartskameravarsler** | Punktkamera bruker samme tilnærmingsfaser; snittfart / strekningskontroll har egen inn-/utboks. Jurisdiksjonsstyrt (Norge/UK opt-in; flere land avslår) — se [`jurisdiction-rules.md`](jurisdiction-rules.md). Første-gangs opt-in-dialog. Virker både på planlagt-rute-korridor og **Look forward**. | Ferdig (kun visning/varsel) |
| **Kartoppdateringer** | Bare når du ber om det — sjekk OpenStreetMap-oppdateringer eller last en fersk region. Aldri i det stille. | Ferdig |
| **Kryss-region / kryss-land** | Destinasjoner utenfor nedlastet data (inkludert annet land, f.eks. Sverige) viser **Map data needed** med riktig Geofabrik-uttrekk — ikke en stille delvis rute. | Ferdig |
| **Diagnostisk logging** | **Tools → Diagnostic logging** (av som standard). Når på, skrives en datert øktlogg under **Intern lagring → Documents → debug** (`navi_session_*.log`) for kopiering over USB/MTP — adb trengs ikke. Dekker GPS, kamera, brytere, ruteplan/trinn, øko, POI, pauser, instruksjoner, drivstoff, system. Lastes ikke opp. **Export diagnostic log** deler siste fil. Detalj: [Innstillinger → Tools](#tools-nedlastinger-og-diagnostisk-logging) og [`debugging.md`](debugging.md#3b-diagnostic-session-log-on-device-file). | Ferdig |
| **Vær-overlay (HUD)** | **Map → Plugins → Weather overlay** (også under **Tools → Plugins**; av som standard). Valgfri MET Norway → Open-Meteo-henting med SQLite-cache og Meteocons-ikoner. HUD-chipen vises på alle zoomnivåer. | Ferdig |
| **Værsymboler på kartet** | Nestet **Show weather symbols on map** under Plugins (av som standard; bryteren vises når Weather overlay er på). Med begge brytere på: **zoom kartet ut** til zoom **12 eller lavere** for regionale vær-ikoner (byer, tettsteder, landsbyer, øynoder, topper, fjellpass). Zoom inn over 12 skjuler dem. På gjeldende MWM-kart tegnes de som Compose-Meteocons over drapen; samme zoom 12-terskel gjelder på MapLibre-reserven. Myk tak 48; 56 px avstand; prioritetstynning. Kandidater kommer fra lokal stedsindeks. | Ferdig |
| **Plugins** | En trygg sandkasse for tillegg finnes; flere produktplugins leveres valgfritt (av som standard): vær, Nearby attractions, IMU, CAT-radio, DATEX og Right-to-roam camping. | Vert klar |

**Maskinvare:** Ekte enhetssjekker inkluderer Samsung Galaxy Tab S6 Lite
(**SM-P613**) og Google Pixel 9a. Bilskjermer trenger fortsatt mer testing i
virkeligheten før dette behandles som klart til levering. Se
[Skjermbilder](#skjermbilder) og
[`real-hardware-testing.md`](real-hardware-testing.md).

## Hva du må laste ned

Ingenting nyttig ligger ferdig i appen. Bruk **Tools** (med internett), deretter
kan du gå frakoblet.

| Nedlasting | Trengs? | Hva det er | Knapp i Tools |
|---|---|---|---|
| **Kartregion (MWM-blader)** | **Ja** for ruting, søk og frakoblet kart | Ferdigbygde CoMaps `.mwm`-blader og Navi-sidecars for en Geofabrik-sti (eksempel: `europe/norway/ostlandet`) | **Download region** |
| **Høyde / DEM** | Valgfritt for bakkeskygge, kurver og øko-bakker | Mapterhorn-høydefliser | **Download terrain DEM (Mapterhorn)** |
| **PBF-reserveuttrekk** | Bare når MWM ikke kan hentes | Geofabrik `.osm.pbf` pluss stedsindeks og rutingpakker på enheten | Samme **Download region** når Navi faller tilbake |
| **Klassiske OSM-oppdateringer** | Valgfritt, bare PBF-reserve | Ferskere Geofabrik-veier/POI-er | **Check for OSM updates** (skjult på MWM-kartstien; aldri automatisk) |

**Minimum for å planlegge rute på gjeldende sti:** **Download region** slik at
de dekkende MWM-bladene ligger på enheten.  
**Minimum for et brukbart frakoblet kartbilde:** samme MWM-nedlasting.  
Foretrekk en **region** (ikke et helt stort land) på nettbrett med begrenset
RAM — se [Minimum maskinvare og lagring](#minimum-maskinvare-og-lagring).

Etter en vellykket MWM-nedlasting **indekserer** Navi ikke regionen.
Indeksering kjører bare på PBF-reserven — se
[MWM-kart og PBF-reserve](#mwm-kart-og-pbf-reserve) og
[Indeksering (bakgrunn etter nedlasting)](#indeksering-bakgrunn-etter-nedlasting).

## MWM-kart og PBF-reserve

Gjeldende produktbygg bruker alltid MWM-klienten. **Download region** prøver
først å installere frakoblede CoMaps-blader fra Navi- / CoMaps-tjenerne.

**PBF er reserven**, ikke standard:

1. **MWM lykkes.** Bladene ligger i appens MWM-mappe. Ruting og søk bruker
   CoMaps-økten. Ingen Geofabrik-PBF, ingen stedsindeks og ingen
   indekskart-konvertering.
2. **MWM-katalog eller filtjener er nede, katalogen er uleselig, eller
   regionen mangler i MWM-bladkartet.** Bakgrunnsinnhenting faller mykt til
   **local-bake**: last ned Geofabrik `{leaf}-latest.osm.pbf`, og indekser
   den på enheten.
3. **Langtur.** Hver korridorregion prøver MWM først. Hvis blad-oppslag eller
   installasjon feiler, faller den regionen tilbake til Geofabrik-PBF.
4. **Tools Download region.** Hvis stien ikke kan mappes til MWM-blader
   (katalog utilgjengelig og ingen lokal alias), starter Tools den klassiske
   pakke- / Geofabrik-køen. Hvis bladene **er** mappet og MWM-installasjonen
   deretter feiler, viser Tools **Map download failed** for det forsøket.
   Langtur og bakgrunnsinnhenting faller fortsatt tilbake til PBF i det
   tilfellet.
5. **Planlegging.** Mens MWM-økten er åpen, bruker Plan CoMaps-planleggeren.
   Manglende blader gir **Missing maps**, ikke en stille PBF-plan.

På PBF-reserven bygger Navi fortsatt stedsindeks og rutingpakker, og
korridorskjeletter må lages for hver nedlastede region før indeksert
planlegging.

## Indeksering (bakgrunn etter nedlasting)

**Denne delen gjelder PBF-reserven og den historiske klassiske stien.** En
vellykket MWM-**Download region** starter ikke stedsindeks eller
pakke-konvertering.

Når PBF-reserven har lagret OpenStreetMap-uttrekket, starter Navi en
**indekseringsjobb i bakgrunnen**. Det er ikke kartbildet på skjermen og
ikke selve `.osm.pbf`-filen alene — det er en engangskonvertering av
uttrekket til kompakte **indekserte pakker** som planleggeren kan laste
raskt, i stedet for å skanne hele uttrekket på hver tur.

Du kan søke og trykke **Plan route** så snart nedlastingen er ferdig. Inntil
indekseringen er ferdig, bruker planlegging den tregere rå `.osm.pbf`-stien.
Tools viser fremdrift som **Indexed maps (background)**; når det står
**Indexed maps: ready (pack-hit)**, bruker neste plan pakkene — typisk ca.
1,5–2 sekunder på referansenettbrettet i stedet for titalls sekunder.

Mens **Plan route** (eller auto-omberegning) kjører på PBF-reservestien,
viker bakgrunnskonvertering og stedsindeks, slik at de ikke konkurrerer om
samme uttrekk. GPS-utløste fartsgrense-kjegle- / veinær-bygginger **hopper
over** i det vinduet (én mistet HUD-oppdatering) og fortsetter på neste
fix etter planen. Planfremdrift har egen kanal, så konverterings-/kjegle-
etiketter ikke flytter planlinjen.

Det bakgrunnsjobben skriver:

| Pakke | Hva den brukes til |
|---|---|
| **Vei- / stinett** | Nettverket A* følger, per reisemåte (bil, fot, sykkel osv.). Store regioner deles i romlige fliser, slik at en 4 GB-klasse enhet ikke må holde hele regionen i RAM samtidig. |
| **POI og barrierer** | Hytter, rasteplasser, overnatting, isbrepolygoner og liknende trekk brukt til hvile-/overnattingsplanlegging og fottursikkerhetsfiltre. |
| **Våtmark** | Myr- og vannpolygoner fottur bruker for å holde seg unna myr (klopp/bru blir på grafen). |

En separat **stedsindeks** (navn til Fra / Via / Til-søk) bygges som del av
nedlastingsknappen, før denne bakgrunnsjobben starter.

Hvis pakker mangler, er utdaterte, eller fortsatt konverteres, fungerer
planlegging likevel via PBF-reservestien. Bygg på nytt fra en fil som allerede
ligger på enheten med **Rebuild indexed maps (local PBF, background)** — uten
ny nedlasting. Mer:
[`indexed-map-format-plan.md`](indexed-map-format-plan.md). Minnebuffert på
svakere 4 GB-enheter under konvertering: [Kjente problemer](#kjente-problemer).

## Når du forlater en nedlastet region

En regionsnedlasting dekker bare den regionens MWM-blader (eller, på
PBF-reserven, det uttrekket og de indekserte pakkene). Navi finner ikke opp
veier eller fliser utenfor det.

**Planlegge en tur som går utenfor dataene dine.** På gjeldende MWM-sti bruker
Plan de installerte CoMaps-bladene. Hvis ruten trenger blader som ikke ligger
på enheten, stopper planlegging med **Missing maps** og tilbyr de bladene.

På PBF-reserven sjekkes From / Via / To mot avgrensningsboksene til nedlastede
Geofabrik-uttrekk.

- Hvis et veipunkt ligger utenfor alle nedlastede områder, **blokkeres**
  planlegging (ingen delvis eller gjettet rute).
- Dialogen **Map data needed** foreslår en nedlasting (for eksempel Vestlandet
  eller Nord-Norge). Du kan laste ned derfra, eller avbryte og velge et annet
  mål.
- Hvis From og To trenger **ulike** landsdeler (eller tilsvarende delinger),
  foreslås et **landsuttrekk** (f.eks. Norge). Planleggeren bruker **én**
  regionsfil og syr ikke sammen to uttrekk til én tur.

**Allerede underveis.** Det finnes ingen kontinuerlig «du forlot kartet»-grense
mens du kjører.

- **Grunnkart:** på gjeldende MWM-sti kommer bildet fra installerte blader og
  oversiktskart. Zoom ut bruker fortsatt de kartene; Navi finner ikke opp
  gatedetaljer utenfor installert dekning. På PBF- / MapLibre-reserven stopper
  flisene der den nedlastede Protomaps-regionen slutter (eller du faller
  tilbake til Liberty på nett hvis nettverk er tilgjengelig).
- **Veiledning:** følger ruten du allerede har planlagt så lenge du holder deg
  til den.
- **Omruting ved avvik:** bruker det lokale regionsuttrekket på nytt. Utenfor
  det uttrekket kan snap / veifinning feile; du får **ikke**
  nedlastingsdialogen fra planlegging ved automatisk omruting. Last ned den
  dekkende regionen under Tools før du trenger å planlegge på nytt der.

Indekserte pakker matcher uttrekket de ble bygget fra. Å forlate det området
betyr ingen frakoblet graf for nye planer — ikke en myk overgang.

## Slik bruker du

Steg-for-steg brukerveiledning (planlegging, Tools, pauser, lagrede steder/ruter,
per-modus valg, pilegrim):
**[How to use Navi](how-to-use.md)** (engelsk).

Et eksempel på en flersone-biltur (OSM ciderprodusenter, sør til nord):
[`cider-route.md`](cider-route.md) (engelsk).

## Slik fungerer funksjonene

**Planlegge rute.** Sett **From** og **To** (og valgfrie **Via**-stopp), velg
reisemåte, deretter **Plan route**. Du kan legge til inntil **fire** via-punkter:
velg **Via**-chipen, velg et sted (eller **Use GPS** / kartmerke **Add as Via**),
søk deretter neste — chipen viser **Via (n/4)** og en liste med fjern-knapper
ligger under sammendraget. From settes ofte med **Use GPS** (velg
**From** / **To** / **Via**-chip først; knappeetiketten følger chipen).
Fotstier krever **Hiking**-modus — planlegging med Car bruker veinettet og
følger ikke stier skikkelig. Et banner **Planning route…** har **Cancel** hvis
du vil stoppe en pågående plan.

**Tur-ETA og OSM-fart.** Motor-ETA før avreise foretrekker OSM
`maxspeed:practical`, deretter skiltet `maxspeed`, deretter
`maxspeed:advisory`, deretter highway-fallback. `minspeed` setter gulv for
motor-ETA og utelukker slike kanter for fot/sykkel. Live HUD / fotoboks bruker
fortsatt `maxspeed:conditional` mot lokal tid. På PBF-reserven må grafpakker
være **format v8 eller v9**; eldre pakker installeres ikke, og den stien
faller tilbake til uttrekket til regionen bygges på nytt.

**Øko vs kortest.** Kortest ignorerer bakker. Øko gjør bratte stigninger
«dyrere». Elektriske modi får noe kreditt for energi tilbake i nedoverbakke.

**Offisielle nettverk.** Valgfri myk preferanse for merkede tur-/sykkelruter
(**Follow official hiking/cycling networks**). Vanlige stier forblir
tilgjengelige, så et hull aldri stenger hele turen. Egne brytere styrer
**nettverkshytter** som via-punkter og om du er **nettverkshytte-medlem** for
overnatting (se [Kjøring / kjøretøy](#kjøring--kjøretøy-trykk-bunnstatus)).

**Høydekurver og bakkeskygge.** Trykk toppstripen: **Contours** tegner
høydeisolinjer; **3D (experimental)** tegner bakkeskygge. De er uavhengige —
én, begge eller ingen. Begge bruker samme Mapterhorn-DEM (nettfliser, eller
**Download terrain DEM** frakoblet). Intervallstige, tellekurve-etiketter og
begrensninger i flatt terreng:
[`map-styles.md`](map-styles.md#elevation-contour-lines-opt-in-independent-of-hillshade).

**Kart dag og natt.** Trykk toppstripen. Standard er **Automatic by sunrise
and sunset at the current position**: dagslys ved GPS-fiks bruker lyst kart;
etter solnedgang bruker kartet mørk stil. Uten fiks teller lokale timer 07–17
som dag. **Follow system setting** er valgfritt. En telefon som står i
systemets mørke modus får likevel lyst kart i dagslys med automatisk
standard. Menyene forblir på lys app-chrome.

**Steder.** Søk fyller Fra / Via / Til. Hva som teller som hytte, rasteplass
osv. er beskrevet i [`poi.md`](poi.md).

**Kartmerking og lagrede steder.** Hold én finger på kartet i ca. **4 sekunder**
for å merke et punkt, sett det som Fra / Via / Til, eller lagre under
**Saved places** (ett navngitt koordinat — ikke en hel **Saved route**).
Brukerveiledning:
[`kartmerking-lagrede-steder.md`](kartmerking-lagrede-steder.md)
(engelsk: [`map-marking-saved-places.md`](map-marking-saved-places.md)).

**Hvile og overnatting.** Hver modus har egne standarder. Lange lastebilturer
kan deles i dager med juridiske hvileregler (EU- eller US-pakker der de er
kjent). Lange bil-/sykkel-/fotturer kan foreslå overnatting. Fottur-overnatting
filtreres bort fra bygninger og isbreer (1 km til isbreens **polygonkant**);
avviste nåler viser en klar grunn. Med **Network hut member** av (standard)
foretrekkes ikke-nettverkshytter; DNT/STF-lignende nettverkshytte er bare
siste utvei og merkes som medlemskapskrevd. Medlemskap gir **ikke** adgang —
det endrer bare overnattingspreferanse. Bryteren **Breaks** i bunnstripen
viser eller skjuler bare påminnelsen — den lager ikke ny hvilelov.

**Kartstriper.** Trykk toppstripen for kart-/skjerminnstillinger. Trykk
bunnstatusen for kjøre-/kjøretøyinnstillinger (modus, pauseintervall, drivstoff,
elsykkel osv.). Bunnstripen viser også **live GPS-fart / skiltet grense**
(km/t eller mph etter **enheter**) når fiks og gjeldende grense er kjent; overskridelse er bare farge i dag
([`current-street.md`](current-street.md)). Talt, eskalerende varsel er en
**pluginspesifikasjon**, ikke levert:
[`plugins/adaptive-speed-warning-spec.md`](plugins/adaptive-speed-warning-spec.md).

**Barnefasiliteter i nærheten.** Hvis OSM mangler tagget barn-/skolevarselskilt,
varsler Navi likevel når skole, barnehage eller lekeplass er i nærheten —
generisk skilt **142**, samme tilnærmingsboks som andre vegskilt. Langs en
**planlagt rute** betyr det innen **200 m** fra korridoren; ved **live kjøring
uten rute** dekker **Look forward** dem innen **300 m** heading-kjegle.
Eksplisitt tagget `NO:142` (eller tilsvarende) går foran denne reserven. Se
[`road-signs.md`](road-signs.md).

**Look forward / Se fremover.** Uten planlagt rute ser GPS-posisjon + heading
**300 m** fremover (±60°) og styrer samme tilnærmingschrome for katalogskilt,
fartshumper, barnesoner, opt-in kamera og kommende skiltet fartsgrense fra
eksisterende veinavn-/cellegraf. Kompakte punkter lastes én gang per region
(ikke omparses hvert GPS-tick). Detaljer: [`road-signs.md`](road-signs.md),
[`route-simulation.md`](route-simulation.md).

**Vær-overlay.** Valgfritt under Map eller Tools → Plugins. HUD-chipen nær
kartet vises på alle zoomnivåer. Nestet **Show weather symbols on map**
tegner regionale fill-ikoner når du zoomer kartet **ut** til zoom 12 eller
lavere; zoom inn skjuler dem. Å slå av Weather overlay slår også av
kartsymbolene.

# Innstillinger

**Språk:** appens menyer er **bare engelsk** i dag. Det finnes ingen
språkmeny ennå, og Navi velger **ikke** UI-språk fra GPS eller SIM-land (det
ville overstyre språket brukeren allerede har satt på telefonen). Denne filen
(`docs/Norwegian.md`) er dokumentasjon, ikke en språkpakke i appen. En
fremtidig oversettelsesplugin (valgbare pakker, **tilbakefall til engelsk**
når en nøkkel mangler) er beskrevet i
[`plugins/i18n-translation-spec.md`](plugins/i18n-translation-spec.md).
En arbeids-CSV for oversettere ligger ved siden av den spesifikasjonen:
[`plugins/translations.csv`](plugins/translations.csv).
Sammenheng for ord og fraser:
[`plugins/translations-context.md`](plugins/translations-context.md).
Engelsk-kolonnen lister land/regioner; dialektkolonner bruker
`land, - område, - dialekt` (dokumentert i i18n-spesifikasjonen).

Innstillinger lagres på enheten (hvile/drivstoff/kjøretøy i en liten database;
kartvisning i app-preferanser).

### Kart / skjerm (trykk toppstripe)

| Innstilling | Enkel forklaring |
|---|---|
| **Compass / Travel / N-up** | Hvordan kartet roterer |
| **Snap rotation back to mode** | Etter manuell rotasjon, gå tilbake til valgt modus (på som standard) |
| **Trip ETA** | Vis tid igjen til målet i bunnstripen |
| **Breaks** | Vis linjen «Break in …» (endrer ikke hvordan stopp planlegges) |
| **Auto-zoom** | Hold valgt zoom mens du beveger deg |
| **3D (experimental)** | Valgfri bakkeskygge på kartet (uavhengig av høydekurver) |
| **Contours** | Valgfrie høydeisolinjer fra Mapterhorn-DEM (uavhengig av 3D; av som standard) |
| **Map tilt** | Tippe kameraet (0° / 35° / 45° / 60°) |
| **Map day and night** | Standard **Automatic by sunrise and sunset at the current position** (lyst kart i dagslys selv om telefonens UI er mørk). **Follow system setting** speiler Androids nattmodus. Bytter MWM-kartstilen |
| **Plugins** | Per-plugin-brytere (Weather overlay + valgfrie kartsymboler; Nearby attractions; DATEX; IMU; CAT radio; Right-to-roam camping; alle av som standard) |

### Kjøring / kjøretøy (trykk bunnstatus)

| Innstilling | Enkel forklaring |
|---|---|
| **Travel mode** | Bil, sykkel, fottur, lastebil, … |
| **Bike type** | Sykkel / elsykkel: **Road / Gravel / MTB** (hard-filtrerer uegnede stier) |
| **Surface routing mode** | Bare bil / lastebil / bobil / motorsykkel: **`car`** (standard) foretrekker gode underlag; **`offroad`** / **`4x4`** slakker vekting. Config/API i dag — ikke bryter i Kjøre-menyen ennå |
| **Follow official hiking/cycling networks** | Fottur / sykkel / elsykkel: myk preferanse for merkede nettverk (vanlige stier fortsatt brukbare) |
| **Use networked cabins** | Fottur / sykkel / elsykkel: tillat DNT/STF-lignende **nettverkshytter** som auto-via / via-kandidater (av som standard). Endrer **ikke** overnattingsmedlemskapsregler |
| **Network hut member (DNT/STF/…)** | Bare fottur: når på, kan overnatting foretrekke nettverkshytter; når av (standard), foretrekk ikke-nettverk og merk nettverkstopp som medlemskapskrevd |
| **Follow pilgrim routes** | Bare fottur; myk preferanse (av som standard), faller tilbake til vanlig fottur |
| **Long trip** | Valgfri flerregions-korridor (av som standard). Når på: pakkekø bare på Wi‑Fi/Ethernet langs ruten, valgfri flyttbar lagring for de pakkene, og personverntekst om BRouter / OpenRouteService for det foreløpige regionanslaget. Statuslinje viser needed / downloading / indexed |
| **Hours between breaks** | Hvor ofte du *ønsker* pause (bil), eller lastebilens pålagte pause-etter-tid |
| **Rest time** | Hvor lenge pausen bør vare (forslag / lastebil sammenhengende pause) |
| **Next break as Time / Distance** | Vis nedtelling i minutter, eller som km/mi ved antatt cruisehastighet |
| **Units** | Metrisk, US (ft / mph) eller UK (mi / mph). Første-gangs standard fra SIM/nettverksland; alltid overstyrbar. UK-høyde forblir meter (ikke US-fot). |
| **Eco mode** | Energikost med bakker (låst på for fottur/sykling) |
| **POI search radius** | Hvor langt til siden planleggeren kan lete etter hytter / stopp |
| **Vehicle limits** | Høyde/bredde/lengde/aksellast for frihøyde |

Ruteplanlegging (**Route**): From / To / Via, Plan, Simulate, unngåelser
(**Avoid motorways** ekskluderer `highway=motorway` / `motorway_link`, `motorroad=yes` / `expressway=yes`, og tofelts enveiskjørt veg med `maxspeed>=90`; E-veg `ref` er bare visning),
lagrede ruter.

### Tools (nedlastinger og diagnostisk logging)

Åpne **Tools** fra planleggingspanelet (samme skjerm som region-/grunnkart-
nedlasting).

| Innstilling / handling | Enkel forklaring |
|---|---|
| **Download region / basemap / DEM** | Frakoblede kartdata (se hva du må laste ned ovenfor) |
| **Pause / Resume / Cancel** | Styr en pågående nedlasting. Regionsnedlasting **gjenopptas etter force-stop** (HTTP Range fra `.partial`-filen) i stedet for å starte på nytt |
| **Check for OSM updates** / **Apply pending** | Valgfri oppdatering; aldri stille autodownload |
| **Weekly update reminder** | Valgfri påminnelse — laster ikke ned selv |
| **Diagnostic logging** | **Debug-bryter** (av som standard). Når **på**, skriver Navi en rør-separert **øktlogg** på enheten så du kan feilsøke planlegging, GPS og innstillinger uten `adb logcat`. Når **av**, skrives ingen ny øktfil, og native per-trinns ruteplan-timing er også av |
| **Export diagnostic log** | Åpner Androids delingsark for siste øktfil (eller ber deg skru logging på først) |
| **Weather overlay** | Valgfritt internettvær under **Plugins** (av som standard). HUD-chip med fill-ikoner på alle zoomnivåer; MET Norway primært, Open-Meteo reserve; cache når frakoblet |
| **Show weather symbols on map** | Nestet bryter under Plugins / Weather overlay (også av som standard). Når begge er på, **zoom kartet ut** til zoom 12 eller lavere for regionale vær-ikoner. Zoom inn over 12 skjuler dem. Å slå av Weather overlay tømmer også kartsymbolene |

**Hva loggen er til:** feilrapporter, planleggingstid (`ROUTE_PLAN` /
`ROUTE_PLAN_STAGES`), og bekreftelse av brytere på ekte maskinvare. Den er
**ikke** et logcat-speil, og Navi **laster den ikke opp**.

**Hvor filen ligger** (USB filoverføring / MTP — adb trengs ikke):

```text
Intern lagring → Documents → debug → navi_session_YYYY-MM-DD_HH-mm-ss.log
```

(Fallback: `Download/debug`, deretter app-privat lagring.) Eldre økter
roteres (siste 10 beholdes). Full kategoriliste:
[`debugging.md`](debugging.md#3b-diagnostic-session-log-on-device-file).

Lengre kontrollister og lastebil-/jurisdiksjonsdetaljer ligger i dokumentene
under [Dokumenter](#dokumenter).

# Pauseteller vs tur-ETA

Disse to tallene i bunnstripen svarer på **ulike spørsmål**. De er ikke ment å
være like hele tiden.

| Linje | Hva den betyr |
|---|---|
| **Break in XXX min** (eller km/mi) | «Når er *neste planlagte pause forfalt*?» — basert på pause**intervallet** ditt (for eksempel hver 2. time) minus hvor lenge du allerede har kjørt siden forrige pause. |
| **ETA XXX min** | «Når forventer vi å *være framme*?» — basert på gjenværende rute. |

Hvis turen bare er **45 minutter**, men pauser er satt til hver **2. time**,
kan du se noe som **Break in 120 min** ved siden av **ETA 45 min**. Det er
forventet: pausepåminnelsen følger intervallet du har satt, ikke slutten av
turen. På en kort tur kan du være framme før pausen er «forfalt».

Andre vanlige grunner til at de skiller lag:

1. **Intervallet er lengre enn turen** — sett kortere «timer mellom pauser»
   (eller godta at midtveis-pause ikke trengs).
2. **Du er et stykke ute på ruten** — pausetiden teller ned fra intervallet;
   ETA teller ned gjenværende vei.
3. **Pause vist som avstand** — minutter omregnes til km/mi med en fast antatt
   cruisehastighet (~80 km/t bare for visning). Det er ikke din live GPS-fart,
   så avstandslinjen er bare et grovt anslag.
4. **Lastebil-juridiske klokker** — i lastebilmodus kan intervallet følge
   kjøretidsregler (for eksempel pause etter 4,5 t kjøring), som fortsatt ikke
   er det samme som «tid til målet».
5. **Før du begynner å bevege deg** — begge linjene bruker plananslag
   (skiltet fart eller fast gange-/sykkelfart). De oppdateres fra faktisk
   fremdrift når GPS eller simulering er i gang.

**Tips:** velg et pauseintervall som passer inn i en typisk kjøredag for turen
din. Det finnes foreløpig ingen knapp for «del denne turen i N like etapper» —
bruk intervallet (og foreslåtte stopp) i stedet.

# Ruting og sikkerhet

Navi hjelper deg å planlegge; den erstatter ikke skjønn, lokal lov eller
forholdene langs stien.

- Fottur og partier utenfor sti kan kreve forsiktighet — bruk øynene og lokal
  kunnskap.
- Standardavstander for villcamping følger en Norge-orientert
  allemannsrettstanke og **gjelder ikke nødvendigvis i andre land**.
- Lastebilhvilepakker gjelder bare der appen kjenner igjen jurisdiksjonen;
  ellers later den ikke som den er et juridisk fartsskriver.
- Behandle kartdata (OpenStreetMap) som muligens ufullstendige eller utdaterte
  til du selv oppdaterer dem.

# Minimum maskinvare og lagring

**Minimum påkrevd maskinvare** for tiltenkt Automotive- / innebygd klasse:

| Del | Minimum / praktisk råd |
|---|---|
| **CPU** | **8 kjerner**, ca. **2 GHz**-klasse |
| **RAM** | **4 GB**. Foretrekk **regionale** uttrekk på den klassen; hele store land i ett jafs er ofte for tungt. |
| **Lagring** | La det være plass til regionsfil, stedsindeks, frakoblet grunnkart og valgfri DEM — ofte flere GB for en region. |
| **GPU** | Gjeldende produktbygg tegner kartet med CoMaps-drapen. MapLibre GLES er fortsatt den klassiske reservestien (verifisert på SM-P613 og Pixel 9a). |

Tiltak i designet: regionale nedlastinger som standard, bufrede grafer,
bygging i bakgrunnen, og arbeidspooler som lar UI få plass. Mer:
[`architecture.md`](architecture.md).

# Skjermbilder

Ekte maskinvare (Samsung Galaxy Tab S6 Lite **SM-P613**). Gjeldende galleri
bruker MWM-katalog **261130** og engelsk UI.

Espa (Falletvegen 11) → Folldal rutebilstasjon (hele korridoren synlig):

![Kart flatt](images/map-flat.png)

![Kart tilt 60°](images/map-tilt.png)

![Kart høydekurver](images/map-contours.png)

![Kart 3D](images/map-3d.png)

![Kart mørk](images/map-dark.png)

Mørk kartstil fra automatisk soloppgang/solnedgang, eller fra **Follow system
setting** når Android nattmodus er på.

Fot `61.15619, 9.82965` → Haugseter fjellstue (ulåste/nettverkshytter + **3D**):

![Fot til Haugseter fjellstue](images/hiking-haugseter.png)

CAT med Hamlib dummy (grønn Dummy-pill):

![CAT Hamlib dummy](images/cat-hamlib-dummy.png)

Testing på bilskjerm er fortsatt åpen —
[`real-hardware-testing.md`](real-hardware-testing.md).

Fullt galleri: [`bilder.md`](bilder.md) (engelsk:
[`pictures.md`](pictures.md)).

# Dokumenter

| Dokument | Hva det er til |
|---|---|
| [`CONTRIBUTING.md`](CONTRIBUTING.md) | Hvordan bidra (engelsk): fork fra **`dev`**, GitHub-grunnlag (PR mot `dev`), bidragsguide (plugin-isolasjon, fuzzing, testresultater i PR), testing, docs, plugins, CI |
| [`fuzzing.md`](fuzzing.md) | Fuzz-mål, hvordan kjøre dem, og håndtering av krasj |
| [`architecture.md`](architecture.md) | Hvordan delene henger sammen |
| [`codebase-map.md`](codebase-map.md) | Hvor man endrer kode for en gitt funksjon |
| [`bilder.md`](bilder.md) / [`pictures.md`](pictures.md) | Skjermbildegallerier |
| [`icons.md`](icons.md) | Hvor ikonfilene ligger, lisens og hvordan man legger til SVG |
| [`map-styles.md`](map-styles.md) | Online vs frakoblet kartutseende; 3D-bakkeskygge; høydekurver |
| [`poi.md`](poi.md) | Stedstyper og søk |
| [How to use Navi](how-to-use.md) | Brukerveiledning (planlegging, Tools, pauser, lagrede steder/ruter, profiler) — engelsk |
| [`cider-route.md`](cider-route.md) | Forslag til **Siderveien** (norsk cider-rute): OSM `brewery=cider`-stopp sør→nord, med Navi-region/etappe-notater — engelsk |
| [`current-street.md`](current-street.md) | Bunn-HUD: veinavn, GPS-fart / skiltet grense, overskridelsesfarge |
| [`road-signs.md`](road-signs.md) | Norske fareskilt, barnesone-nærhet, Look forward (300 m kjegle), tilnærmingsfaser |
| [`kartmerking-lagrede-steder.md`](kartmerking-lagrede-steder.md) | Trykk-og-hold (4 s) og lagrede steder (engelsk: [`map-marking-saved-places.md`](map-marking-saved-places.md)) |
| [`historisk-bakgrunn.md`](historisk-bakgrunn.md) | Rast/vei-grunnlag for pauseintervaller (fottur/sykling) |
| [`ec-561-truck-rest.md`](ec-561-truck-rest.md) | EU lastebil kjøre-/hviletid |
| [`fmcsa-truck-rest.md`](fmcsa-truck-rest.md) | US lastebil kjøre-/hviletid |
| [`jurisdiction-rules.md`](jurisdiction-rules.md) | Land-/regionregelpakker |
| [`osm-updates.md`](osm-updates.md) | Valgfrie kartoppdateringer |
| [`android-build.md`](android-build.md) | Bygge Android-appen |
| [`build-linux.md`](build-linux.md) | Linux- / skrivebordsbygg (verktøy, gpsd, adb) |
| [`build-macos.md`](build-macos.md) | macOS-bygg (verktøy, Android NDK, adb) |
| [`build-windows.md`](build-windows.md) | Windows-bygg (MSVC, verktøy, Android NDK, adb) |
| [`debugging.md`](debugging.md) | Feilsøking |
| [`real-hardware-testing.md`](real-hardware-testing.md) | Sjekkliste for fysisk enhet |
| [`status.md`](status.md) | Hvilke dokumenter er live status vs historikk |
| [`future-proofing-audit-2026-07.md`](future-proofing-audit-2026-07.md) | Fremtidssikring / åpne risikoer |
| [`indexed-map-format-plan.md`](indexed-map-format-plan.md) | Indekserte rutingkart (fased evaluering) |
| [`plugins.md`](plugins.md) | Plugin-vert og veikart (av/på; USB/Bluetooth) |

Se `docs/`-mappen for mer spesialiserte emner (stemme, APRS, ECU, formler osv.).

# Plugins

En sandkasse for plugins finnes, så fremtidige tillegg kan kjøre trygt.
Flere produktplugins leveres valgfritt (av som standard): Weather overlay
(HUD-chip på alle zoomnivåer; valgfrie kartsymboler når du zoomer ut til zoom
12 eller lavere), Nearby attractions, IMU, CAT-radio, DATEX og
Right-to-roam camping. Oversikt:
[`plugins.md`](plugins.md). Systemkrav: hver plugin skal kunne **slås av/på**,
og maskinvareplugins skal kunne snakke over **USB** / **Bluetooth** via verten.

| Spesifikasjon | Emne |
|---|---|
| [`plugins/i18n-translation-spec.md`](plugins/i18n-translation-spec.md) | Fremtidige UI-språk (bare engelsk i dag). Oversettertabell: [`translations.csv`](plugins/translations.csv); sammenheng: [`translations-context.md`](plugins/translations-context.md) |
| [`plugins/right-to-roam-camping-spec.md`](plugins/right-to-roam-camping-spec.md) | Villcamping-forslag (plugin, ikke kjerne) |
| [`plugins/safety-resupply.md`](plugins/safety-resupply.md) | Drivstoff-/vannforsyning |
| [`plugins/weather-plugin.md`](plugins/weather-plugin.md) | Vær-overlay — HUD-chip på alle zoomnivåer, pluss valgfrie regionale kartsymboler når du zoomer ut til zoom 12 eller lavere (Meteocons-ikoner levert; gjest ikke levert) |
| [`plugins/weather-icons-reference.md`](plugins/weather-icons-reference.md) | Hva hvert vær-ikon betyr (fill-stil) |
| [`plugins/instrument-cluster-agl-spec.md`](plugins/instrument-cluster-agl-spec.md) | Eksportere nav-tilstand og tilnærmingsvarsler til instrumentcluster |
| [`plugins/animated-icons-spec.md`](plugins/animated-icons-spec.md) | Animerte ikoner |
| [`plugins/custom-alert-sounds-spec.md`](plugins/custom-alert-sounds-spec.md) | Korte varselyder (skilt, kamera, overskridelse-earcon) |
| [`plugins/horse-trekking-spec.md`](plugins/horse-trekking-spec.md) | Ridning: forsyning og adgangsveiledning (Hiking er midlertidig stopgap) |
| [`plugins/adaptive-speed-warning-spec.md`](plugins/adaptive-speed-warning-spec.md) | Talt, eskalerende fartsvarsel (prosenttrinn; ikke levert) |
| [`plugins/poi-lookahead-cone-spec.md`](plugins/poi-lookahead-cone-spec.md) | Fremover-kjegle for attraksjoner, fiske, bryggeri/sider (vert UniFFI + rolig HUD; standard AV) |
| [`plugins/lora-mesh-party-spec.md`](plugins/lora-mesh-party-spec.md) | LoRa mesh party over Meshtastic: Navi viser andre medlemmer (navn, posisjon, sist hørt); passasjerens telefon bruker den vanlige Meshtastic-appen på egen node (planlagt; ikke levert) |
| [`plugins/voice-command.md`](plugins/voice-command.md) | Talt navigere / lagre sted / nærmeste POI (ASR/TTS på enheten; ikke levert). Skilt fra sving-for-sving [`voice-guidance.md`](voice-guidance.md) |

## Ikoner (hvor de ligger)

Kart-, sving-, POI- og statusikoner er filer i repoet — de lages ikke ved
kjøring. Forfatterguide, oppslagsrekkefølge og lisenser: [`icons.md`](icons.md).

| Sti | Hva som ligger der |
|---|---|
| [`core/src/icons/`](../core/src/icons/) | **Fullt sett** (kilde for skrivebord / kjerne). Mest Navit (**GPL v2**). Egne Navi-filer her inkluderer `leaf.svg` (øko) og `speed_camera.svg`. |
| [`app/src/main/assets/icons/`](../app/src/main/assets/icons/) | Android **lean-pakke** — en nedskalert kopi som følger med hver APK. Nøkler som mangler her faller tilbake til `unknown.svg` på enheten. |
| [`core/src/icons/road-signs/`](../core/src/icons/road-signs/) | Norske trafikkskilt-SVG-er (**NLOD 2.0**, ikke Navit). Android-kopi: [`app/src/main/assets/icons/road-signs/`](../app/src/main/assets/icons/road-signs/). |
| [`core/src/icons/aprs/`](../core/src/icons/aprs/) | APRS-symboler for bevegelige ikoner. Android-kopi: [`app/src/main/assets/icons/aprs/`](../app/src/main/assets/icons/aprs/). |
| [`app/src/main/res/mipmap-*`](../app/src/main/res/) | Android-**launcher** (startskjerm / app-skuff). Egen Navi-merkevare, ikke fra Navit. |
| [`docs/icons/open-app.svg`](icons/open-app.svg) | Splash- / åpne-app-merke (Inkscape-kilde). Android-drawables: `app/src/main/res/drawable/ic_splash*.xml`. |

For å legge til eller overstyre et kart-/POI-ikon, legg en SVG i `core/src/icons/`
(og kopier den inn i Android lean-pakken hvis den skal vises på enheten). Se
[`icons.md`](icons.md).

# Kodestandarder og bidrag

Les **[`CONTRIBUTING.md`](CONTRIBUTING.md)** (engelsk) først. Den forklarer
hvordan du **forker** [github.com/Supermagnum/Navi](https://github.com/Supermagnum/Navi),
sjekker ut **`dev`**, holder forken oppdatert, og åpner en pull request med
**base-gren `dev`**. Klone-stegene under [Bygge og installere](#bygge-og-installere)
er for et lokalt bygg; de erstatter ikke en fork hvis du vil sende inn en
endring.

Kortversjon av CI-forventninger:

| Område | Forventning |
|---|---|
| Rust | `cargo fmt`, Clippy uten advarsler, tester |
| Kotlin | ktlint, detekt, enhetstester |
| Android | `./gradlew :app:assembleDebug` |

## Bidragsguide

Kodebidrag må holde plugin-sandkassen, testes med fuzzing, og ta med enhets-/CI-
og fuzzing-resultater i pull requesten. Full tekst (engelsk), kommandoer og
faktiske isolasjons- og fuzz-stier:
[`CONTRIBUTING.md`](CONTRIBUTING.md#contributor-guide).

1. **Plugin-isolasjon.** Plugins kjører isolert fra verten. Bidrag må ikke
   bryte isolasjonen, gi udeklarert vertstilgang eller omgå av/på.
   Se [`plugins.md`](plugins.md) og
   `cargo test -p navi-plugin-host --test isolation`.
2. **Fuzzing.** Bidrag må testes med fuzzing. Mål og kjøring:
   [`fuzzing.md`](fuzzing.md).
3. **Testresultater i PR.** Lim inn kommandoene du kjørte, bestått/ikke
   bestått, fuzz-varighet og antall krasj / tidsavbrudd / OOM (pluss
   dekningsnotater når libFuzzer skrev dem).

# Bygge og installere

Hent koden fra GitHub. Utvikling skjer på **`dev`** (nyeste funksjoner);
**`main`** er standardgren ved `git clone` (en vanlig `git clone` sjekker ut
`main`). Installer Git ved behov
(`sudo apt install git` på Debian/Ubuntu — andre systemer i
[`build-linux.md`](build-linux.md#getting-the-code)).

**For å bygge eller installere lokalt** (uten pull request):

```bash
git clone https://github.com/Supermagnum/Navi.git
cd Navi
git checkout dev
```

**For å bidra med en endring:** ikke bare klone denne URL-en. Fork repoet,
klone **din** fork, og jobb på **`dev`** — steg for steg i
[`CONTRIBUTING.md`](CONTRIBUTING.md#fork-from-dev-and-basic-github-usage)
(engelsk).

## Installer en forhåndsbygd APK

### F-Droid

Se toppnivå-seksjonen [F-Droid](#f-droid) for pakke-URL (`no.navi.app`),
fdroiddata-oppskrift og at indeksversjonen kan ligge bak GitHub-sideload.
APK-ene under er for testere og utviklere som trenger et bestemt GitHub-bygg
(eller ikke kan bruke F-Droid). APK-er publiseres som
[GitHub Release-filer](https://github.com/Supermagnum/Navi/releases), ikke som
filer i git-treet.

### Release-APK (for testere)

Bruk den **signerte release**-bygget — det er det maskinvaretestere skal
installere når de ikke bruker F-Droid. APK-en er signert med prosjektets
upload-nøkkel, så Android godtar den som en vanlig installasjon (ikke usignert
eller bare debug).

| Fil | Rolle |
|---|---|
| [`navi-release.apk`](https://github.com/Supermagnum/Navi/releases/download/v0.5.17-beta/navi-release.apk) | **Installer denne** — signert release-APK (`versionName` **0.5.17-beta** / `versionCode` **52**; arm64-v8a + x86_64) |
| [`navi-0.5.17-beta.apk`](https://github.com/Supermagnum/Navi/releases/download/v0.5.17-beta/navi-0.5.17-beta.apk) | Samme signerte release-APK under F-Droid- / `docs/RELEASING.md`-navnet |
| [`SHA256SUMS`](https://github.com/Supermagnum/Navi/releases/download/v0.5.17-beta/SHA256SUMS) | SHA-256-sjekksum for integritet |
| [`SHA256SUMS.asc`](https://github.com/Supermagnum/Navi/releases/download/v0.5.17-beta/SHA256SUMS.asc) | Løsrevet GPG-proveniens (ikke Android APK-signering) |

Du trenger ikke Rust/NDK-verktøykjede for å installere den.

1. På enheten: slå på **Utvikleralternativer** og tillat installasjon fra
   nettleser eller filbehandler (`adb` trengs bare for USB-installasjon).
2. Last ned
   [`navi-release.apk`](https://github.com/Supermagnum/Navi/releases/download/v0.5.17-beta/navi-release.apk)
   fra
   [v0.5.17-beta-utgivelsen](https://github.com/Supermagnum/Navi/releases/tag/v0.5.17-beta)
   (eller siste filer på
   [GitHub Releases](https://github.com/Supermagnum/Navi/releases/latest)).
3. Valgfri integritetssjekk på PC (last ned `SHA256SUMS`, `SHA256SUMS.asc` og
   `navi-release.apk` i samme mappe):

```bash
sha256sum -c SHA256SUMS
gpg --verify SHA256SUMS.asc SHA256SUMS
```

4. Hvis en eldre Navi-bygg med **annen signatur** allerede er installert,
   avinstaller først (`adb uninstall no.navi.app` eller Innstillinger → Apper).
5. Installer og start:

```bash
adb install -r navi-release.apk
adb shell am start -n no.navi.app/.MainActivity
```

På enheten kan du også åpne nedlastingslenken i nettleseren og trykke på
den nedlastede APK-en (tillat installasjon fra nettleseren hvis du blir bedt om
det).

Denne APK-en er signert med prosjektets **upload**-nøkkel (lokal sideload-nøkkel
— ikke Play-produksjonssignering). Det er den tiltenkte tester-bygget, ikke
debug-nøkkelen.

### Debug-APK (kun utviklere)

En **debug-signert** APK publiseres som
[`navi-debug.apk`](https://github.com/Supermagnum/Navi/releases/download/v0.5.17-beta/navi-debug.apk)
(arm64-v8a + x86_64, samme pakke som
`./gradlew :app:assembleDebug`). Bruk den bare til rask lokal røyktest når du
ikke tester release-signeringsstien.

```bash
adb install -r navi-debug.apk
adb shell am start -n no.navi.app/.MainActivity
```

Nedlasting i nettleser:
[`navi-debug.apk`](https://github.com/Supermagnum/Navi/releases/download/v0.5.17-beta/navi-debug.apk).

For å bygge fra kilde, følg avsnittene nedenfor.

## Android-appen (alle vertsplattformer)

APK-en bygges likt på **Linux**, **macOS** og **Windows**: kompiler `libnavi.so`
med NDK, deretter Gradle. Vertsspesifikk oppsett (SDK-stier, NDK-clang, `adb`)
står i OS-guidene; felles oppskrift er
[`android-build.md`](android-build.md).

| Vert | Installer verktøy, NDK, `adb` | Deretter |
|---|---|---|
| Linux | [`build-linux.md`](build-linux.md) | [`android-build.md`](android-build.md) |
| macOS | [`build-macos.md`](build-macos.md) | samme |
| Windows | [`build-windows.md`](build-windows.md) (**Git Bash** for `scripts/*.sh`; `.\gradlew.bat` fra PowerShell) | samme |

**Én gang per maskin:** Rust Android-mål, JDK 17, Android SDK (API 36), NDK,
og `ANDROID_HOME` / `ANDROID_NDK_HOME`. Pek `.cargo/config.toml` mot NDK-ens
verts-prebuilt (`linux-x86_64`, `darwin-arm64` / `darwin-x86_64`, eller
`windows-x86_64`).

### Emulator (x86_64-bilde)

```bash
# Fra repo-roten (bash: Linux/macOS, eller Git Bash på Windows)
export ANDROID_HOME=…                 # se OS-guiden for typisk sti
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/<version>"
rustup target add x86_64-linux-android   # én gang
./scripts/build-android-native.sh x86_64-linux-android release
./gradlew :app:assembleDebug          # Windows PowerShell: .\gradlew.bat …
./gradlew :app:installDebug
./scripts/launch-navi-emulator.sh
```

### Nettbrett / telefon (arm64)

```bash
export ANDROID_HOME=…
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/<version>"
rustup target add aarch64-linux-android   # én gang
./scripts/build-android-native.sh aarch64-linux-android release
./gradlew :app:assembleDebug
./gradlew :app:installDebug
adb shell am start -n no.navi.app/.MainActivity
```

Bekreft at APK-en inneholder arm64-biblioteket:

```bash
unzip -l app/build/outputs/apk/debug/app-debug.apk | grep 'lib/arm64-v8a/libnavi.so'
```

### Utgivelsesbygg (APK / AAB)

Debug bruker Android **debug**-nøkkel. Et **release**-pakke er det du sidelaster
som utgivelse, kjører F-Droid-lignende sjekker på, eller røyktester som AAB.

1. **Native bibliotek** for hver ABI du leverer (butikk-AAB trenger vanligvis begge):

```bash
export ANDROID_HOME=…
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/<version>"
./scripts/build-android-native.sh aarch64-linux-android release
./scripts/build-android-native.sh x86_64-linux-android release
```

2. **Lokal opplastingsnøkkel** (valgfritt, anbefalt for installerbar release).
   Lager gitignorert `app/keystore/navi-upload.jks` — **kun lokal testing**, ikke
   Play-produksjonssignering:

```bash
./scripts/make-upload-keystore.sh
```

3. **Bygg**:

```bash
./gradlew :app:assembleRelease
# → app/build/outputs/apk/release/app-release.apk

./gradlew :app:bundleRelease
# → app/build/outputs/bundle/release/app-release.aab
```

4. **Installer release-APK** (annen signatur enn debug — avinstaller debug først
   hvis `adb` nekter oppgradering):

```bash
adb uninstall no.navi.app
adb install -r app/build/outputs/apk/release/app-release.apk
adb shell am start -n no.navi.app/.MainActivity
```

Mer detalj (bundletool, F-Droid Podman): engelsk
[README — Release build](../README.md#release-build-apk--aab) og
[`android-build.md`](android-build.md).

## Skrivebord / kjerne (valgfritt)

| Vert | Guide |
|---|---|
| Linux (`navi-desktop`, gpsd, kjernetester) | [`build-linux.md`](build-linux.md) |
| macOS | [`build-macos.md`](build-macos.md) |
| Windows | [`build-windows.md`](build-windows.md) |

### Arbeidsområdets struktur

- `core/` — ruting, steder, hvileregler, ikoner (Rust). Ikon-SVG-er: `core/src/icons/`
- `navi-ffi/` — bro til Android og andre verter
- `app/` — Android-UI (Kotlin). Ikonpakke på enheten: `app/src/main/assets/icons/`
- `plugin-host/` / `plugin-sdk/` / `plugins/` — fremtidige plugins
- [`architecture.md`](architecture.md) — hvordan det henger sammen

### Vertstester (eksempler)

```bash
cargo test -p driver-break-core --test planner_options_routes
cargo test -p navi-plugin-host --test isolation -- --nocapture
```

Store kartfil-integrasjonstester er vanligvis merket `#[ignore]` og trenger
fiksturer under `core/target/integration-fixtures`. Se
[`test-results.md`](test-results.md).

# Hvor kartdataene kommer fra

Navi er **offline-first**. Nett brukes bare når du selv velger å laste ned
eller oppdatere.

| Data | Kilde | Brukes til |
|---|---|---|
| Veier, steder og kartbilde | CoMaps / MWM-blader og Navi-sidecars (gjeldende sti) | Ruting, søk og frakoblet kart |
| PBF-reserveuttrekk | OpenStreetMap via Geofabrik `.osm.pbf` | Ruting og søk når MWM ikke kan hentes |
| Kartoppdateringer | MWM-katalogoppdatering, eller Geofabrik-diff på reserven | Bare valgfri oppdatering |
| Høyde | Offentlige DEM-fliser | Øko / bakker; Mapterhorn-DEM styrer også bakkeskygge og høydekurver |
| Klassisk kartbilde | OpenFreeMap Liberty (online) eller Protomaps PMTiles (frakoblet) | Reserve / eldre MapLibre-sti |
| Posisjon | Enhetens GPS (eller gpsd på Linux) | Hvor du er |
| Ikoner | Medfølgende Navit-avledet SVG | Markører og svinger |

Land-/regionvisuelle uttrekk kan også lages med
[PMT-splitter](https://github.com/Supermagnum/PMT-splitter/tree/main).

# Kjente problemer

- **Plugins:** flere produktplugins leveres valgfritt (Weather overlay, Nearby
  attractions, IMU, CAT-radio, DATEX, Right-to-roam camping). Andre listede
  spesifikasjoner er fortsatt fremtidig arbeid.
- **UI-finish:** skjermene fungerer, men trenger fortsatt visuell opprydding på
  bilskjermer.
- **Bevegelige ikoner:** tegnes med Compose-overlegg i dag; native
  kartsymbol-lag er ikke hovedstien ennå.
- **Kart / GPU-særheter:** gjeldende produktbygg tegner kartet med CoMaps-drapen.
  MapLibre GLES er fortsatt PBF- / klassisk reserve etter nettbrettsjekker.
  Noen emulator- og telefon-GPU-oppsett har historisk krasjet eller vasket ut
  bakkeskygge. Detaljer i [`map-styles.md`](map-styles.md)
  og [`debugging.md`](debugging.md).
- **Bare-i-skjermbilde innsjøkant:** en myk blå kant rundt vann kan dukke opp i
  skjermbilder, men ikke under vanlig bruk — se
  [`map-styles.md`](map-styles.md).
- **Treg fotturplan på store områder (løst):** overnattingsbygninger bruker et
  1,5 km korridorfilter og én PBF-skanning for POI + bygninger (nøyaktig 150 m
  allemannsretten-sjekk uendret). Målt på DNT Åkersætra→Rondvassbu
  (~**139,9 km** korridor; `overnight_scan_bench`, debug): bbox-alle
  **102 556 bygninger / ~180,7 s** lasting → korridor **487 bygninger / ~83,1 s**
  lasting (tidligere ~177,6 s for en hel plan når bbox-alle matet
  overnattingssjekker). Gjenværende kostnad er mest obligatorisk
  full-extract-dekoding pluss andre PBF-skanninger under planlegging.
  Under en forgrunnsplan viker bakgrunnskonvertering/stedsindeks, og
  GPS-kjegle-/veinær-bbox-bygging hopper over, slik at samtidige PBF-lesere
  ikke strekker pack-miss-planer til mange minutter (se
  [Indeksering](#indeksering-bakgrunn-etter-nedlasting)).
- **Pauseteller ≠ tur-ETA:** med vilje — se
  [Pauseteller vs tur-ETA](#pauseteller-vs-tur-eta).
- **Fineste høydekurveintervall i flatt terreng er ikke fullt verifisert.**
  På nær-zoom kan 5 m / 25 m-stigen se sparsom ut eller mangle ringer på
  virkelig flate steder (DEM-prøveavstand vs isolinje-terskel). Fjellområder
  (for eksempel Gjendebu) er regresjonsstedet. Detalj:
  [`map-styles.md`](map-styles.md#elevation-contour-lines-opt-in-independent-of-hillshade).
- **Ikke implementert ennå:** sjekk av om koden kan optimaliseres for
  tegning/rendering.

# TODO

(Bare fremtidig arbeid — leverte funksjoner står i tabellen Funksjoner over.)

**UI-språkpakker** — menyene er bare engelsk i dag. En fremtidig `i18n` /
`ui_translation`-plugin skal gi valgbare språk med **tilbakefall til engelsk**
når en oversettelse eller pakke mangler. Spesifikasjon:
[`plugins/i18n-translation-spec.md`](plugins/i18n-translation-spec.md).
Ikke utled UI-språk fra GPS eller SIM-land. Ikke innfør en språkbryter før den
pluginen finnes.

Visnings**enheter** (metrisk / US / UK) er levert (kjøreinnstillinger). Norske
fartsgrenseskilt forblir offisielle km/t-plater; mph-*platekunst* er fortsatt
fremtid (`new-signs/`). Frakoblede Protomaps-etiketter for alkoholutsalg
(`pois.kind=alcohol`, z16+) er levert — se [`map-styles.md`](map-styles.md).

**Historiske norske/norrøne avstandsenheter** som valgbar visningsmodus
(f.eks. rast, dagsvei, fjerdingvei), ved siden av de eksisterende
Metric / US / UK-profilene. Bare visning — historisk/kulturell modus, ikke
standard og ikke et seriøst navigasjonsalternativ til metrisk/imperial.
**Fart:** norrøn **mil per time** kan erstatte km/t; mindre avstander
(steinens kast, pileskudd, fjerdingvei, …). Trenger en designrunde før
implementering (hvilke avstands-/fartsfelt, samspill med `DisplayUnits`,
periode-spesifikk eller ett kanonisk omregningssett).
Kontekst og omregningstall: [README — TODO](../README.md#todo).

Engelsk: [README — TODO](../README.md#todo).
