# MonLycée — Application Android Kiosque (Contrôle Parental Transparent)

Application Android native (Kotlin, Jetpack `ViewModel` + Coroutines, `OkHttp`, `WebView`) qui connecte automatiquement l'élève à `https://psn.monlycee.net/` via les cookies fournis par le serveur FastAPI/Playwright, sans jamais afficher la page de login ni stocker de mot de passe sur le téléphone.

---

## 1. Configuration (`SERVER_URL`, `API_KEY`, `PARENT_PIN`)

1. Copier `local.properties.example` vers `local.properties` (ce fichier est ignoré par Git via `.gitignore`) :
   ```properties
   sdk.dir=C\:\\Users\\<vous>\\AppData\\Local\\Android\\Sdk
   SERVER_URL=https://votre-serveur.exemple.com
   API_KEY=votre_cle_api_secrete
   PARENT_PIN=1234
   ```
   - `SERVER_URL` doit obligatoirement utiliser **HTTPS** (validation TLS active).
   - `API_KEY` est envoyé uniquement dans le header `Authorization: Bearer <API_KEY>`.
   - `PARENT_PIN` protège l'écran **Paramètres (Parent)** dans le menu `⋮` (permet de modifier `SERVER_URL` et la liste blanche de domaines sans recompiler).

*(Aucune clé ni mot de passe n'est écrit en dur dans le code source, et les cookies ne sont jamais journalisés ni écrits sur disque hors stockage interne de la `WebView`.)*

---

## 2. Compilation de l'APK Debug

Depuis le dossier `android-app/` :

- **Linux / macOS** :
  ```bash
  ./gradlew assembleDebug
  ```
- **Windows (PowerShell)** :
  ```powershell
  .\gradlew.bat assembleDebug
  ```

L'APK généré se trouve ici :
`android-app/app/build/outputs/apk/debug/app-debug.apk`

---

## 3. Installation sur le téléphone

Via ADB (avec débogage USB activé) :
```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
Ou en copiant `app-debug.apk` sur l'appareil puis en l'ouvrant depuis l'application **Fichiers**.

---

## 4. Activation de l'épinglage d'écran (Screen Pinning)

1. Sur le téléphone, ouvrir **Paramètres → Sécurité et confidentialité → Autres paramètres de sécurité → Épinglage d'applications** (ou *Épinglage d'écran*).
2. Activer **Épinglage d'applications** et cocher **Demander le code PIN/schéma avant de désépingler**.
3. Lancer **MonLycée**, puis :
   - Soit ouvrir le menu `⋮` dans l'app et appuyer sur **Épingler l'écran**,
   - Soit ouvrir la vue **Applications récentes**, toucher l'icône **MonLycée** en haut de la carte et choisir **Épingler**.

Une fois épinglée, l'élève reste dans **MonLycée** (et le bouton Retour de l'application ne quitte pas l'app).

---

## 5. À vérifier manuellement lors du premier test réel

1. **Domaines exacts de Pronote utilisés par l'établissement** :
   - Par défaut, la liste blanche autorise `monlycee.net`, `*.monlycee.net`, `iledefrance.fr`, `*.iledefrance.fr`, `index-education.net`, `*.index-education.net`.
   - Vérifier si l'instance Pronote du lycée passe par un sous-domaine `*.index-education.net` (ex. `075xxxx.index-education.net`), un domaine académique (`*.ac-paris.fr`, `*.ac-creteil.fr`, `*.ac-versailles.fr`), ou un autre domaine ENT/régional. Si un écran « Site non autorisé » apparaît au clic sur Pronote, relever le domaine affiché et l'ajouter via **Paramètres (Parent)** (ou dans `KioskConfigStore.DEFAULT_ALLOWED_DOMAINS`).
2. **Parcours d'authentification Pronote (CAS ENT vs session directe)** :
   - Vérifier si l'accès à Pronote depuis MonLycée passe par le CAS/Keycloak de l'ENT (avec les cookies déjà injectés) ou déclenche une redirection contenant `keycloak` / `login-actions` / `/auth/`.
   - Si Pronote déclenche un flux `/auth/` alors que le serveur `/get-cookies` ne couvre que `psn.monlycee.net`, il faudra confirmer côté serveur Playwright que la visite de Pronote (ou le ticket CAS) est bien incluse dans les cookies retournés, ou ajuster la détection d'expiration si besoin.
3. **Codes d'erreur serveur** :
   - Tester une requête hors plage horaire (`403` avec `{"detail": "..."}`) et vérifier que le message exact du serveur s'affiche avec le bouton **Réessayer**.
   - Tester une mauvaise `API_KEY` (`401`) et la perte de réseau.
