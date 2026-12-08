# Ouver translation glossary

Key terms of the app in each locale, so every screen uses the same word for the same thing. English is the source and fallback. `scripts/check-strings.mjs` reads the two tables "Checked terms" and "Exceptions" below: keep their columns and the backticks.

## Register per locale

| Locale | Register | How it reads |
|---|---|---|
| pt (pt-PT) | Formal, without «você» | Imperative and third person: «Toque», «Diga», «a sua voz». European Portuguese only: telemóvel, ecrã, transferir, ficheiro (never celular, tela, baixar, arquivo). |
| de | Formal «Sie» | «Tippen Sie», «Ihre Stimme». Nouns in their usual German compounds (Untertitel-Verlauf). |
| fr | Formal «vous» | «Appuyez», «votre voix». Typographic apostrophe ’ and a non-breaking space before « : ; ? ! ». |
| it | Informal «tu» | «Tocca», «la tua voce», as Android itself speaks Italian. |
| es (es-ES) | Informal «tú» | «Toca», «tu voz», as Android itself speaks Spanish in Spain. European Spanish: móvil, descargar. |

Deaf community wording, in every locale: identity-first and neutral. "Deaf" is pt «surdo», de «gehörlos», fr «sourd», it «sordo», es «sordo». Never «deficiente auditivo», «taubstumm», «sourd-muet», «sordomuto» or «sordomudo». No therapy or medical claims: the trainer is practice, not therapy.

## Checked terms

Where the English text of a string contains the English pattern (case ignored, matched at the start of a word), the translation must contain one of the locale's patterns (case ignored). Patterns are regular expressions; alternatives are separated by " / ". A dash means that locale is not checked for the term.

| English | pt | de | fr | it | es |
|---|---|---|---|---|---|
| `deaf` | `surd` | `gehörlos` | `sourd` | `sord` | `sord` |
| `caption` | `legend` | `untertitel` | `sous-titr` | `sottotitol` | `subtítul` |
| `trainer` | `treino` | `training` | `entraînement` | `allenament` | `entrenamient` |
| `voice profile` | `perfi[ls] de voz` | `stimmprofil` | `profils? vocal` / `profils vocaux` | `profil[oi] vocal[ei]` | `perfil(es)? de voz` |
| `dictionar` | `dicionário` | `wörterbuch` | `dictionnaire` | `dizionari` | `diccionario` |
| `data copy` | `cópias? dos dados` | `datenkopie` | `copies? des données` | `copi[ae] dei dati` | `copias? de (los )?datos` |
| `safety cop` | `cópias? de segurança` | `sicherheitskopie` | `copies? de sécurité` | `copi[ae] di sicurezza` | `copias? de seguridad` |
| `speech model` | `modelos? de fala` | `sprachmodell` | `modèles? vocal` / `modèles vocaux` | `modell[oi] vocal[ei]` | `modelos? de voz` |
| `settings` | `definições` | `einstellungen` | `paramètres` | `impostazioni` | `ajustes` |
| `device` | `dispositivo` | `gerät` | `appareil` | `dispositiv` | `dispositivo` |
| `display` | `ecrã` | `display` | `écran` | `display` | `pantalla` |
| `notification` | `notifica` | `benachrichtigung` | `notification` | `notific` | `notificaci` |
| `history` | `histórico` | `verlauf` | `historique` | `cronologia` | `historial` |
| `smartband` | `pulseira` | `armband` | `bracelet` | `braccialetto` | `pulsera` |
| `microphone` | `microfone` | `mikrofon` | `micro` | `microfono` | `micrófono` |
| `phone` | `telemóve` | `smartphone` / `telefon` | `téléphone` | `telefon` | `móvil` / `teléfono` |
| `download` | `transf` | `herunter` / `download` | `télécharg` | `scaric` | `descarg` |

## Exceptions

Strings where a checked term is used in another sense, or where the translation rightly leaves it out. Each row names the string, the locale and the English pattern it is exempt from.

| String | Locale | English pattern | Why |
|---|---|---|---|
| `trainer_title` | es | `trainer` | Shorter title «Práctica»: «Entrenamiento» did not fit the 360 dp header (user, M13a-4). |
| `nav_trainer` | es | `trainer` | Same name as the page title (user, M13a-4). |
| `trainer_title` | fr | `trainer` | Shorter title «Exercices» (user, M13a-4). |
| `nav_trainer` | fr | `trainer` | Same name as the page title (user, M13a-4). |
| `trainer_title` | it | `trainer` | Shorter title «Esercizi» (user, M13a-4). |
| `nav_trainer` | it | `trainer` | Same name as the page title (user, M13a-4). |
| `history_title` | pt | `caption` | Shorter title «Histórico» for 360 dp (user, M13a-4). |
| `history_title` | fr | `caption` | Shorter title «Historique» (user, M13a-4). |
| `history_title` | it | `caption` | Shorter title «Cronologia» (user, M13a-4). |
| `history_title` | es | `caption` | Shorter title «Historial» (user, M13a-4). |
| `add_pairing_title` | pt | `display` | Shorter title «A emparelhar»; the page names the display (user, M13a-4). |
| `add_pairing_title` | de | `display` | Shorter title «Kopplung» (user, M13a-4). |
| `add_pairing_title` | fr | `display` | Shorter title «Appairage» (user, M13a-4). |
| `add_pairing_title` | it | `display` | Shorter title «Abbinamento» (user, M13a-4). |
| `add_pairing_title` | es | `display` | Shorter title «Vinculando» (user, M13a-4). |
| `devices_mic_device` | pt | `device` | Tab label «Ouver» beside «Telemóvel» (user, M13a-4). |
| `devices_mic_device` | es | `device` | Tab label «Ouver», as in pt: «Dispositivo Ouver» did not fit 360 dp (user, M13a-4b). |
| `devices_mic_device` | it | `device` | Tab label «Ouver», as in pt (user, M13a-4b). |
| `speak_warning_title` | fr | `warning message` | Card title «Alerte»: «Avertissement» did not fit beside the pencil at 360 dp (user, M13a-4b). |
| `relay_allow_access` | de | `notification` | Button «Zugriff erlauben» under the access title (user, M13a-4). |

## Other terms (not checked by the script)

Feature names and short labels. They are too short or too inflected to check by pattern, so the reviewer checks them by eye.

| English | pt | de | fr | it | es |
|---|---|---|---|---|---|
| Live captions | Legendas em direto | Live-Untertitel | Sous-titres en direct | Sottotitoli in tempo reale | Subtítulos en directo |
| Captions (tab) | Legendas | Untertitel | Sous-titres | Sottotitoli | Subtítulos |
| Speak (tab) | Falar | Sprechen | Parler | Parla | Hablar |
| Dictionary (tab) | Dicionário | Wörterbuch | Dictionnaire | Dizionario | Diccionario |
| Trainer (tab) | Treino | Training | Entraînement | Allenamento | Entrenamiento |
| Devices (tab) | Dispositivos | Geräte | Appareils | Dispositivi | Dispositivos |
| Settings (tab) | Definições | Einstellungen | Paramètres | Impostazioni | Ajustes |
| Ouver display | Ecrã Ouver | Ouver-Display | Écran Ouver | Display Ouver | Pantalla Ouver |
| Call me mode | Modo Chamar-me | Rufname-Modus | Mode Appelez-moi | Modalità Chiamami | Modo Llámame |
| Smartband mode | Modo pulseira | Armband-Modus | Mode bracelet | Modalità braccialetto | Modo pulsera |
| Notification relay | Reencaminhar notificações | Benachrichtigungen weiterleiten | Relais des notifications | Inoltro notifiche | Reenvío de notificaciones |
| Warning message | Mensagem de aviso | Hinweistext | Message d’avertissement | Messaggio di avviso | Mensaje de aviso |
| Hide my own speech | Ocultar a minha fala | Eigene Sprache ausblenden | Masquer ma propre parole | Nascondi il mio parlato | Ocultar mi propia voz |
| Voice recognition | Reconhecimento de voz | Stimmerkennung | Reconnaissance des voix | Riconoscimento delle voci | Reconocimiento de voces |
| Voice profile | Perfil de voz | Stimmprofil | Profil vocal | Profilo vocale | Perfil de voz |
| Speaker A | Orador A | Sprecher A | Locuteur A | Interlocutore A | Hablante A |
| Take (one recording of a word) | Toma | Aufnahme | Prise | Ripresa | Toma |
| Teach (a word) | Ensinar | Beibringen | Apprendre | Insegna | Enseñar |
| Speech model | Modelo de fala | Sprachmodell | Modèle vocal | Modello vocale | Modelo de voz |
| Language model | Modelo de língua | Sprachmodell | Modèle de langue | Modello linguistico | Modelo de idioma |
| Data copy | Cópia dos dados | Datenkopie | Copie des données | Copia dei dati | Copia de datos |
| Safety copy | Cópia de segurança | Sicherheitskopie | Copie de sécurité | Copia di sicurezza | Copia de seguridad |
| Text-to-speech | Texto para voz | Text-in-Sprache | Synthèse vocale | Sintesi vocale | Texto a voz |
| Nearby devices (Android permission) | Dispositivos próximos | Geräte in der Nähe | Appareils à proximité | Dispositivi nelle vicinanze | Dispositivos cercanos |
| Hiss / pop / puff / hum (trainer cues) | chiado / explosão / sopro / zumbido | Zischen / Plopp / Hauch / Summen | sifflement / explosion / souffle / bourdonnement | sibilo / scoppio / soffio / ronzio | siseo / explosión / soplo / zumbido |
| Best try | Melhor tentativa | Bester Versuch | Meilleur essai | Miglior tentativo | Mejor intento |

## Words that are never translated

- Practice targets and practice words (`trainer_ex_*`, `trainer_pw_*`) are words of the trainer language. The script fails if a locale holds them.
- Calibration words (`trainer_word_*`) are also trainer-language words; a locale may copy them unchanged, but need not.
- Proper names and licences in `attribution.xml` (marked not translatable); only each "use" line is translated.
- Ouver, Android, Bluetooth, USB, GitHub, Vosk, OUVIR.
