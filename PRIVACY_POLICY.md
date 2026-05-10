# Privacy Policy / Datenschutzerklärung

**Last updated / Stand:** 2026-05-03

---

## English

### 1. Overview

This Privacy Policy describes how the Android app **LibreSpeedy** processes data.

LibreSpeedy is a privacy-focused client for self-hosted LibreSpeed-compatible speed test servers. The app does **not** create user accounts, does **not** use advertising SDKs, does **not** use analytics or tracking tools, and does **not** sell personal data.

The app only communicates with the speed test server URL entered by the user. During a speed test, the app sends and receives randomly generated binary data in order to measure ping, jitter, download speed, and upload speed.

Even if the app itself is designed to minimize data processing, certain technical data such as IP addresses may still be processed when network connections are made. Under the GDPR, such technical data can qualify as personal data.

### 2. Controller

The controller responsible for data processing within the meaning of the GDPR is:

**Oliver Seuffert**  
**Germany**  

If you publish an imprint/legal notice, you should ensure that the controller information here matches that information.

### 3. What data the app processes

LibreSpeedy is designed to process as little data as possible. Depending on how you use the app, the following data may be processed:

#### a) Server URL entered by the user
- The server URL entered by the user is stored locally on the device so the app can remember it for the next launch.
- This data is stored in the app's local settings on the device.

#### b) Network and connection data
- When the app contacts the configured server, the server and the network infrastructure necessarily receive technical connection data, such as:
  - the device's IP address,
  - date and time of the request,
  - requested endpoint,
  - protocol/network information,
  - transfer volume and timing data.
- This happens solely because the app must establish a network connection in order to perform a speed test or verify server reachability.

#### c) Speed test traffic
- During download and upload tests, the app exchanges randomly generated binary payload data with the user-configured server.
- This data is used only to measure bandwidth and is not intended to contain personal content entered by the user.

#### d) IP information returned by the test server
- For technical display purposes, the app may request IP address information from the configured test server (for example via a LibreSpeed-compatible `getIP.php` endpoint).
- The returned IP address may be shown in the app so the user can see which IPv4 or IPv6 address is being used for the test.

#### e) Network state information on the device
- The app uses Android's network state APIs to detect actual connectivity changes.
- This is used to stop a running test, show a status message, and re-check whether the configured server is reachable.

### 4. What data the app does not process

LibreSpeedy does **not**:

- create user accounts,
- require registration,
- use advertising identifiers,
- use analytics or crash reporting SDKs,
- access contacts, photos, media, microphone, camera, or location,
- collect personal profiles,
- transmit data to the developer's own backend for analytics, marketing, or profiling purposes.

### 5. Purposes of processing

Data processing is limited to the following purposes:

- saving the user-entered server URL locally,
- checking whether the configured speed test server is reachable,
- performing ping, jitter, download, and upload measurements,
- displaying the user's current test IP information returned by the configured server,
- reacting to network changes so broken or invalid test results can be avoided,
- providing the core functionality of the app.

### 6. Legal bases under the GDPR

Where the GDPR applies, processing is based in particular on the following legal bases:

- **Art. 6(1)(b) GDPR** - processing necessary to provide the functionality requested by the user, in particular when using the configured speed test server.
- **Art. 6(1)(f) GDPR** - legitimate interests in providing a stable, secure, and technically functional app, including saving the configured server URL locally, detecting network changes, and preventing invalid measurements.

If mandatory legal retention obligations apply in individual cases, processing may also be based on **Art. 6(1)(c) GDPR**.

### 7. Recipients and third-party servers

The app itself does not send measurement or usage data to a developer-operated analytics backend.

However, the app connects to the **server specified by the user**. The operator of that server receives the technical requests needed to provide the speed test. This may include IP addresses and connection metadata that arise automatically from HTTP(S) communication.

The operator of the user-configured server is **independently responsible** for data processing on that server. Their privacy practices are outside the control of LibreSpeedy.

If you use a server operated by a third party, you should also review that server operator's privacy policy.

### 8. Storage duration

- The configured server URL is stored locally on the device until the user changes it, clears app data, or uninstalls the app.
- Measurement values shown during use are processed in memory and are not intended to be permanently stored by the app.
- Technical connection data may be processed temporarily by the configured server or by network providers according to their own policies.

### 9. Backups and device transfer

Android backup or device-transfer mechanisms may, depending on the user's device settings and Android behavior, include app data stored locally on the device.

This may include the locally saved server URL. LibreSpeedy is not intended to back up usage profiles or analytics data, but users should be aware that standard Android backup features may copy locally stored app settings to the user's Google account or a new device, depending on platform settings.

### 10. Permissions used by the app

LibreSpeedy currently uses the following Android permissions:

- `INTERNET` - required to contact the configured speed test server.
- `ACCESS_NETWORK_STATE` - required to detect network changes and re-check reachability.

These permissions are used solely for the technical operation of the app.

### 11. International data transfers

Because the app connects to the server URL entered by the user, data may be transmitted to servers located outside the European Union or the European Economic Area if the user chooses such a server.

The user decides which server to use. The developer does not control the location or legal environment of third-party servers selected by the user.

### 12. Your rights under the GDPR

If the GDPR applies to the processing of your personal data, you may have the following rights, subject to the applicable legal requirements:

- right of access (Art. 15 GDPR),
- right to rectification (Art. 16 GDPR),
- right to erasure (Art. 17 GDPR),
- right to restriction of processing (Art. 18 GDPR),
- right to data portability (Art. 20 GDPR),
- right to object (Art. 21 GDPR),
- right to lodge a complaint with a supervisory authority (Art. 77 GDPR).

If you have questions about data protection, please contact the controller listed above.

### 13. Google Play disclosure summary

For transparency toward users and app stores:

- the app does not use advertising SDKs,
- the app does not use analytics/tracking SDKs,
- the app does not create user accounts,
- the app does not collect personal data for sale or marketing,
- the app only communicates with the user-configured speed test server to provide the requested measurement functionality.

**AI-assisted development:** Portions of this app were developed with AI coding assistance. The AI tooling operated within the developer's local IDE during development and did not process any end-user data. No user data collected or processed by this app is shared with any AI system at runtime.

### 14. Changes to this Privacy Policy

This Privacy Policy may be updated if the app's functionality or legal requirements change. The current version should be published together with the app listing and, where applicable, inside the app or the project website/repository.

---

## Deutsch

### 1. Überblick

Diese Datenschutzerklärung beschreibt, wie die Android-App **LibreSpeedy** Daten verarbeitet.

LibreSpeedy ist ein datenschutzfreundlicher Client für selbst gehostete, LibreSpeed-kompatible Speedtest-Server. Die App erstellt **keine** Benutzerkonten, verwendet **keine** Werbe-SDKs, **keine** Analyse- oder Tracking-Tools und verkauft **keine** personenbezogenen Daten.

Die App kommuniziert ausschließlich mit der vom Nutzer eingegebenen Speedtest-Server-URL. Während eines Geschwindigkeitstests sendet und empfängt die App zufällig erzeugte Binärdaten, um Ping, Jitter, Download-Geschwindigkeit und Upload-Geschwindigkeit zu messen.

Auch wenn die App selbst auf eine möglichst datensparsame Verarbeitung ausgelegt ist, können bei Netzwerkverbindungen technisch notwendige Daten wie IP-Adressen verarbeitet werden. Solche technischen Daten können nach der DSGVO personenbezogene Daten sein.

### 2. Verantwortlicher

Verantwortlicher im Sinne der DSGVO ist:

**Oliver Seuffert**  
**Deutschland**  

Falls ein Impressum veröffentlicht wird, sollten die Angaben hier mit den Angaben im Impressum übereinstimmen.

### 3. Welche Daten die App verarbeitet

LibreSpeedy ist so gestaltet, dass so wenig Daten wie möglich verarbeitet werden. Je nach Nutzung können insbesondere folgende Daten verarbeitet werden:

#### a) Vom Nutzer eingegebene Server-URL
- Die vom Nutzer eingegebene Server-URL wird lokal auf dem Gerät gespeichert, damit die App sie beim nächsten Start wiederverwenden kann.
- Diese Daten werden in den lokalen App-Einstellungen auf dem Gerät gespeichert.

#### b) Netzwerk- und Verbindungsdaten
- Wenn die App den konfigurierten Server kontaktiert, erhalten der Server und die beteiligte Netzinfrastruktur notwendigerweise technische Verbindungsdaten, insbesondere:
  - die IP-Adresse des Geräts,
  - Datum und Uhrzeit der Anfrage,
  - den aufgerufenen Endpunkt,
  - Protokoll-/Netzwerkinformationen,
  - Übertragungsvolumen und Zeitdaten.
- Dies geschieht ausschließlich deshalb, weil zur Durchführung eines Speedtests oder zur Erreichbarkeitsprüfung eine Netzwerkverbindung aufgebaut werden muss.

#### c) Speedtest-Datenverkehr
- Während der Download- und Upload-Tests tauscht die App zufällig erzeugte binäre Nutzdaten mit dem vom Nutzer konfigurierten Server aus.
- Diese Daten dienen ausschließlich der Bandbreitenmessung und sollen keine vom Nutzer eingegebenen persönlichen Inhalte enthalten.

#### d) Vom Testserver zurückgelieferte IP-Informationen
- Zu technischen Anzeigezwecken kann die App IP-Adressinformationen vom konfigurierten Testserver abrufen (zum Beispiel über einen LibreSpeed-kompatiblen `getIP.php`-Endpunkt).
- Die zurückgelieferte IP-Adresse kann in der App angezeigt werden, damit der Nutzer sehen kann, welche IPv4- oder IPv6-Adresse für den Test verwendet wird.

#### e) Netzstatus-Informationen auf dem Gerät
- Die App verwendet die Android-Netzstatus-APIs, um tatsächliche Änderungen der Netzwerkverbindung zu erkennen.
- Dies dient dazu, laufende Tests abzubrechen, einen Statustext anzuzeigen und die Erreichbarkeit des konfigurierten Servers erneut zu prüfen.

### 4. Welche Daten die App nicht verarbeitet

LibreSpeedy:

- erstellt **keine** Benutzerkonten,
- erfordert **keine** Registrierung,
- verwendet **keine** Werbe-IDs,
- verwendet **keine** Analyse-, Tracking- oder Crash-Reporting-SDKs,
- greift **nicht** auf Kontakte, Fotos, Medien, Mikrofon, Kamera oder Standort zu,
- erstellt **keine** personenbezogenen Profile,
- übermittelt **keine** Daten an ein Entwickler-Backend zu Analyse-, Marketing- oder Profiling-Zwecken.

### 5. Zwecke der Verarbeitung

Die Datenverarbeitung beschränkt sich auf folgende Zwecke:

- lokale Speicherung der vom Nutzer eingegebenen Server-URL,
- Prüfung, ob der konfigurierte Speedtest-Server erreichbar ist,
- Durchführung von Ping-, Jitter-, Download- und Upload-Messungen,
- Anzeige der vom konfigurierten Server zurückgemeldeten aktuellen Test-IP,
- Reaktion auf Netzwerkwechsel, um fehlerhafte oder ungültige Messergebnisse zu vermeiden,
- Bereitstellung der Kernfunktionen der App.

### 6. Rechtsgrundlagen nach DSGVO

Soweit die DSGVO anwendbar ist, erfolgt die Verarbeitung insbesondere auf Grundlage der folgenden Rechtsgrundlagen:

- **Art. 6 Abs. 1 lit. b DSGVO** - Verarbeitung, die erforderlich ist, um die vom Nutzer angeforderte Funktionalität bereitzustellen, insbesondere bei der Nutzung des konfigurierten Speedtest-Servers.
- **Art. 6 Abs. 1 lit. f DSGVO** - berechtigtes Interesse an der Bereitstellung einer stabilen, sicheren und technisch funktionsfähigen App, insbesondere an der lokalen Speicherung der konfigurierten Server-URL, der Erkennung von Netzwerkwechseln und der Vermeidung ungültiger Messungen.

Soweit im Einzelfall gesetzliche Aufbewahrungspflichten bestehen, kann die Verarbeitung zusätzlich auf **Art. 6 Abs. 1 lit. c DSGVO** beruhen.

### 7. Empfänger und Server Dritter

Die App selbst sendet keine Mess- oder Nutzungsdaten an ein vom Entwickler betriebenes Analyse-Backend.

Die App verbindet sich jedoch mit dem **vom Nutzer angegebenen Server**. Der Betreiber dieses Servers erhält die technischen Anfragen, die zur Bereitstellung des Speedtests erforderlich sind. Dazu können IP-Adressen und Verbindungsmetadaten gehören, die bei der HTTP(S)-Kommunikation automatisch anfallen.

Der Betreiber des vom Nutzer konfigurierten Servers ist für die Datenverarbeitung auf diesem Server **eigenständig verantwortlich**. Dessen Datenschutzpraxis liegt außerhalb des Einflussbereichs von LibreSpeedy.

Wenn ein Server eines Dritten verwendet wird, sollte zusätzlich auch dessen Datenschutzerklärung geprüft werden.

### 8. Speicherdauer

- Die konfigurierte Server-URL wird lokal auf dem Gerät gespeichert, bis der Nutzer sie ändert, App-Daten löscht oder die App deinstalliert.
- Während der Nutzung angezeigte Messwerte werden im Arbeitsspeicher verarbeitet und sollen von der App nicht dauerhaft gespeichert werden.
- Technische Verbindungsdaten können vom konfigurierten Server oder von Netzwerkdienstleistern vorübergehend nach deren eigenen Regeln verarbeitet werden.

### 9. Backups und Geräteübertragung

Android-Backup- oder Geräteübertragungsmechanismen können - abhängig von den Einstellungen des Nutzers und dem Verhalten der Android-Plattform - lokal gespeicherte App-Daten einbeziehen.

Dazu kann auch die lokal gespeicherte Server-URL gehören. LibreSpeedy ist nicht darauf ausgelegt, Nutzungsprofile oder Analysedaten zu sichern. Nutzer sollten jedoch beachten, dass die standardmäßigen Android-Backup-Funktionen lokal gespeicherte App-Einstellungen je nach Plattformkonfiguration in ein Google-Konto oder auf ein neues Gerät übertragen können.

### 10. Von der App verwendete Berechtigungen

LibreSpeedy verwendet derzeit folgende Android-Berechtigungen:

- `INTERNET` - erforderlich, um den konfigurierten Speedtest-Server zu kontaktieren.
- `ACCESS_NETWORK_STATE` - erforderlich, um Netzwerkänderungen zu erkennen und die Erreichbarkeit erneut zu prüfen.

Diese Berechtigungen werden ausschließlich für den technischen Betrieb der App verwendet.

### 11. Internationale Datenübermittlungen

Da die App sich mit der vom Nutzer eingegebenen Server-URL verbindet, können Daten auch an Server außerhalb der Europäischen Union oder des Europäischen Wirtschaftsraums übermittelt werden, wenn der Nutzer einen solchen Server auswählt.

Welche Server verwendet werden, entscheidet der Nutzer selbst. Der Entwickler hat keinen Einfluss auf den Standort oder den rechtlichen Rahmen von durch den Nutzer ausgewählten Servern Dritter.

### 12. Ihre Rechte nach der DSGVO

Soweit die DSGVO auf die Verarbeitung Ihrer personenbezogenen Daten anwendbar ist, haben Sie - vorbehaltlich der jeweiligen gesetzlichen Voraussetzungen - insbesondere folgende Rechte:

- Recht auf Auskunft (Art. 15 DSGVO),
- Recht auf Berichtigung (Art. 16 DSGVO),
- Recht auf Löschung (Art. 17 DSGVO),
- Recht auf Einschränkung der Verarbeitung (Art. 18 DSGVO),
- Recht auf Datenübertragbarkeit (Art. 20 DSGVO),
- Recht auf Widerspruch (Art. 21 DSGVO),
- Recht auf Beschwerde bei einer Aufsichtsbehörde (Art. 77 DSGVO).

Bei Fragen zum Datenschutz wenden Sie sich bitte an den oben genannten Verantwortlichen.

### 13. Hinweis für Google Play / Transparenz

Zur Transparenz gegenüber Nutzern und App-Stores gilt:

- die App verwendet keine Werbe-SDKs,
- die App verwendet keine Analyse-/Tracking-SDKs,
- die App erstellt keine Benutzerkonten,
- die App erhebt keine personenbezogenen Daten zum Verkauf oder für Marketingzwecke,
- die App kommuniziert ausschließlich mit dem vom Nutzer konfigurierten Speedtest-Server, um die gewünschte Messfunktion bereitzustellen.

**KI-unterstützte Entwicklung:** Teile dieser App wurden mit KI-Unterstützung entwickelt. Das KI-Tool wurde ausschließlich lokal in der Entwicklungsumgebung des Entwicklers eingesetzt und verarbeitet keine Nutzerdaten. Nutzerdaten, die von dieser App erfasst oder verarbeitet werden, werden zu keiner Zeit an ein KI-System weitergegeben.

### 14. Änderungen dieser Datenschutzerklärung

Diese Datenschutzerklärung kann aktualisiert werden, wenn sich die Funktionen der App oder die rechtlichen Anforderungen ändern. Die jeweils aktuelle Fassung sollte zusammen mit dem App-Eintrag und - soweit vorhanden - in der App oder auf der Projektwebseite bzw. im Repository veröffentlicht werden.

