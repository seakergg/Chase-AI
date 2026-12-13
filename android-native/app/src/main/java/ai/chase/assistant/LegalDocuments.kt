package ai.chase.assistant

internal object LegalDocuments {
    const val VERSION = "2026-12-13-v1"
    const val TERMS = """CHASE AI – FELHASZNÁLÁSI FELTÉTELEK
Verzió: 1.0 · Hatályos: 2026. december 13.

1. Elfogadás és rendeltetés
A CHASE AI fejlesztői előzetes, mesterségesintelligencia-alapú asszisztens. Az alkalmazás használatával elfogadod ezeket a feltételeket és az Adatvédelmi tájékoztatót. Ha nem fogadod el őket, ne használd az alkalmazást. Kiskorú felhasználó csak a szülője vagy törvényes képviselője engedélyével használja, amennyiben ezt a helyi jog vagy a szolgáltatók feltételei megkövetelik.

2. Saját felelősség és előzetes verzió
Az alkalmazást saját felelősségedre használod. A CHASE AI „adott állapotban”, fejlesztői előzetesként érhető el. Előfordulhatnak hibák, adatvesztés, pontatlan vagy hiányos válaszok, kompatibilitási problémák és szolgáltatáskiesések. Nincs garantált rendelkezésre állás, pontosság, adatmegőrzés vagy adott feladatra való alkalmasság. A jogszabályok által megengedett mértékben a fejlesztő kizárja a közvetett károkért és az AI-kimenet kizárólagos felhasználásából eredő károkért való felelősséget. Ez nem korlátozza azokat a fogyasztói jogokat és felelősségi eseteket, amelyek jogszabály alapján nem zárhatók ki.

3. AI-kimenetek ellenőrzése
Az AI hibázhat, kitalálhat tényeket, elavult vagy félrevezető információt adhat, illetve hibás kódot készíthet. Minden fontos választ, kódot, fájlmódosítást és műveletet ellenőrizz, mielőtt felhasználod. Ne támaszkodj kizárólag a CHASE-re egészségügyi, jogi, pénzügyi, biztonsági vagy sürgősségi döntésekben. Az alkalmazás nem helyettesít szakembert vagy segélyszolgálatot.

4. Engedélyek és automatizálás
A mikrofon, fájlok, GitHub és Android Kisegítő lehetőségek funkciói csak a szükséges Android- vagy alkalmazásengedélyek megadásával működnek. A képernyővezérlés külön bekapcsolást igényel az alkalmazásban és az Android beállításaiban. Ha engedélyezed, a CHASE az aktív képernyő látható tartalmát feldolgozhatja, és a nevedben műveleteket végezhet. Csak megbízható feladatokra engedélyezd, és bármikor vond vissza az Android beállításaiban. YOLO módban a kijelölt munkamappában a megjelölt fájlmódosítások külön fájlonkénti jóváhagyás nélkül is végrehajthatók; használat előtt készíts biztonsági mentést. A GitHub-commitok külön megerősítést igényelnek.

5. Külső szolgáltatások
A GitHub-integráció a GitHub szolgáltatásait, a képgenerálás a beállított képgeneráló API-t, a beszédfelismerés pedig az Androidon elérhető beszédfelismerő szolgáltatót használhatja. E szolgáltatók saját feltételei és adatvédelmi szabályai is érvényesek. A külső API-k használata adatforgalmi vagy díjfizetési kötelezettséggel járhat; a díjakat és feltételeket használat előtt ellenőrizd. Ne adj meg olyan adatot, amelynek továbbítására nincs jogosultságod.

6. Tiltott használat
Ne használd az alkalmazást jogellenes tevékenységre, mások adatainak vagy fiókjainak jogosulatlan elérésére, csalásra, zaklatásra, kár okozására, biztonsági intézkedések megkerülésére vagy mások jogainak megsértésére. Tartsd be az érintett szolgáltatások szabályait és a vonatkozó jogszabályokat.

7. Változások és megszűnés
A fejlesztő módosíthatja, felfüggesztheti vagy megszüntetheti az alkalmazást és a feltételeket. A lényeges feltételváltozás új elfogadást kérhet. A használatot bármikor abbahagyhatod; az alkalmazás eltávolítása törli az alkalmazás privát helyi adatait az Android szokásos működése szerint, de a külső szolgáltatóknál már tárolt adatokat nem feltétlenül.

8. Kapcsolat és jog
A projekt támogatási és hibajelentési felülete: https://github.com/seakergg/Chase-AI/issues. A kötelező fogyasztóvédelmi és adatvédelmi jogaidat ezek a feltételek nem írják felül. A fejlesztői előzeteshez kapcsolódó esetleges jogvitákra az alkalmazandó kötelező jogszabályok irányadók.

A feltételek elfogadása nem jelent lemondást olyan jogaidról, amelyekről jogszabály alapján nem mondhatsz le."""
    const val PRIVACY = """CHASE AI – ADATVÉDELMI TÁJÉKOZTATÓ
Verzió: 1.0 · Utolsó frissítés: 2026. december 13.

1. Ki kezeli az adatokat?
A CHASE AI projekt fenntartója/kiadója kezeli az alkalmazás működéséhez szükséges adatokat. Projektoldal és kapcsolat: https://github.com/seakergg/Chase-AI/issues. Ez fejlesztői előzeteshez készített tájékoztató; nyilvános, üzletszerű terjesztés előtt a kiadó hivatalos nevét, postai címét és közvetlen adatvédelmi kapcsolattartási e-mail-címét fel kell tüntetni.

2. Milyen adatokat kezel az alkalmazás?
• Beszélgetések: a chat-előzmény legfeljebb 200 üzenetig az alkalmazás privát tárhelyén tárolódik. A tartalom az eszközön marad, amíg törlöd az előzményeket vagy eltávolítod az alkalmazást.
• Helyi AI-modell: a kiválasztott GGUF modell az alkalmazás privát tárhelyére másolódik. A helyi modellnek küldött prompt és beszélgetési kontextus az eszközön kerül feldolgozásra.
• Beállítások: például a kiválasztott modell, a hangmód, az avatár, a YOLO és a képernyővezérlés engedélyezési állapota helyi alkalmazásbeállításokban tárolódhat.
• Fájlok: csak az Android fájlválasztójában vagy mappaválasztójában általad kiválasztott fájlokhoz/mappákhoz fér hozzá. A programozási funkció a kiválasztott szövegfájlokat a helyi modellnek adhatja át; a YOLO mód a kiválasztott munkamappában fájlokat hozhat létre vagy módosíthat.
• Mikrofon és beszéd: a hangbevitelhez és a Hello Chase funkcióhoz mikrofonengedély szükséges. A Hello Chase a készülék on-device beszédfelismerőjét használja, ha elérhető. A normál hívásmód Android SpeechRecognizer szolgáltatóját használja; az eszköz vagy a beszédfelismerő szolgáltató beállításaitól függően a hang feldolgozása nem feltétlenül kizárólag helyi.
• Képernyőadatok: kizárólag az Automation kiadásban, és csak az alkalmazáson belüli, valamint az Android Kisegítő lehetőségek beállításában adott külön engedély után. A szolgáltatás az aktív képernyő látható, nem jelszómezőből származó szövegét és kezelőelemeit olvashatja, és műveleteket végezhet.
• GitHub-adatok: ha bekapcsolod az integrációt, a megadott hozzáférési token, a kiválasztott repository adatai és az általad kért fájlműveletek a GitHub API-val kommunikálnak. A token Android Keystore által védett helyi titkosított tárolóban van.
• Képgenerálás: ha használod, a prompt és a szükséges API-kérés a kiválasztott képgeneráló szolgáltatóhoz kerül. Az API-kulcs a jelenlegi implementációban csak az adott képernyő-munkamenet memóriájában marad, nem kerül a forráskódba vagy tartós helyi tárolóba.

3. Mikor kerül adat külső szolgáltatóhoz?
A CHASE helyi modellje alapértelmezésben helyben dolgozik, és az alkalmazás nem továbbítja automatikusan a teljes chatelőzményt egy CHASE felhőszerverre. Külső adatátvitel akkor történik, amikor kifejezetten külső funkciót használsz:
• GitHub: a kiválasztott repository műveletei a GitHubhoz kerülnek.
• Képgenerálás: a kép promptja és a kérés a konfigurált képgeneráló API szolgáltatójához kerül.
• Beszédfelismerés: az Android beszédfelismerő szolgáltatója feldolgozhatja a hangot; ennek módját a készülék és a szolgáltató adatvédelmi tájékoztatója határozza meg.
A külső szolgáltatók a saját szabályaik szerint kezelhetik az adatokat, akár más országban is. A szolgáltatók adatkezelését a CHASE fejlesztője nem irányítja.

4. Mire használjuk az adatokat?
Az adatok az asszisztens funkcióinak biztosítására, a beszélgetések és beállítások megőrzésére, az általad kért fájl- és GitHub-műveletek elvégzésére, a hangfunkciók működtetésére és a képgenerálási kérés teljesítésére szolgálnak. A jelenlegi Android projektben nincs beépített reklám- vagy analitikai SDK, és nincs szándékos CHASE-központú háttértelemetria.

5. Megőrzés és törlés
A chat-előzményeket az alkalmazás Új chat funkciójával törölheted. A helyi modelleket és alkalmazásadatokat a beállításokban, illetve az Android alkalmazásadat-kezelőjében távolíthatod el. A fájlmappákhoz adott Android-hozzáférés az Android beállításaiban visszavonható. A képernyővezérlés és a mikrofon engedélye szintén visszavonható az Android beállításaiban. A GitHubon vagy más külső szolgáltatónál már létrejött adatokat külön, az adott szolgáltatónál kell törölnöd.

6. Biztonság
A beszélgetési adatok az alkalmazás privát tárhelyén vannak. A GitHub-token Android Keystore-alapú védelemmel tárolódik. Az alkalmazás nem kérhet tőled jelszót, egyszer használatos kódot vagy helyreállító kódot a CHASE chatben. Ennek ellenére egy elveszett, feltört vagy rosszindulatú programokkal fertőzött eszköz kockázatot jelenthet. A képernyővezérlést csak szükség esetén engedélyezd.

7. Gyermekek és kiskorúak
A szolgáltatás nem kifejezetten gyermekeknek készült. Kiskorúak a szülőjük vagy törvényes képviselőjük közreműködésével használják, és tartsák be a külső szolgáltatók korhatár- és hozzájárulási feltételeit.

8. Az érintettek jogai
Az alkalmazandó adatvédelmi jog alapján kérheted a személyes adataidhoz való hozzáférést, azok helyesbítését, törlését vagy kezelésének korlátozását, illetve tiltakozhatsz az adatkezelés ellen. A helyben tárolt adatok nagy részét közvetlenül az alkalmazásban vagy az Android beállításaiban kezelheted. Külső szolgáltatóknál kezelt adatokkal kapcsolatban az adott szolgáltatóhoz is fordulnod kell. Panaszt tehetsz az illetékes adatvédelmi felügyeleti hatóságnál.

9. Módosítások
A tájékoztató változhat, ha új adatkezelési funkció kerül az alkalmazásba vagy megváltozik egy meglévő. A lényeges változás új elfogadást kérhet.

Fontos: ez a dokumentum a jelenlegi fejlesztői előzetes ismert működését írja le, nem minősül jogi tanácsnak vagy független auditnak. Nyilvános terjesztés előtt a tényleges kiadói jogi személy adatait, az adatkezelés jogalapjait, a megőrzési időket és a külső szolgáltatók pontos listáját jogi/adatvédelmi szakértővel ellenőrizni kell."""
}
