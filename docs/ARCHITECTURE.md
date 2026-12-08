# Architecture

Sources are in `app/src/main/java/com/conure/browser/`.

| File | Role |
|---|---|
| MainActivity.kt | Browser screen, tabs, navigation, permissions |
| WebEngine.kt | WebView configuration, request blocking, errors |
| HomeView.kt, TabsOverview.kt, PageActivity.kt | Start page, tab list, library and settings screens |
| Shield.kt, FilterRules.kt | Blocking and list updates |
| Tabs.kt, Profiles.kt, Db.kt, Prefs.kt | State and local storage |

## Future: Conure Vault (design only, not implemented)
Goal: sync so that the server only ever holds ciphertext.
- A random 256-bit vault key is made on the first device and never sent in readable form.
- It is wrapped on-device with the Android Keystore. Other devices receive it by QR code, or from a copy
  encrypted under a key derived from a recovery passphrase (Argon2id, random salt).
- Each record is encrypted with AES-256-GCM, a fresh nonce, and its type, id and version as associated data.
- The server stores opaque ids, versions and ciphertext. It still learns sizes, timing and IP addresses.
- Rollback protection and an independent review are needed before claiming end-to-end encryption.
