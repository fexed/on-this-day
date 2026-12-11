# Google Play release checklist

## Assets (`store/graphics`)
- [x] App icon 512×512 (`app-icon-512.png`)
- [x] Feature graphic 1024×500
- [ ] Phone screenshots (take real device screenshots yourself, min 2)
- [ ] 7"/10" tablet screenshots (optional)

## Text
- [x] Listing: `store/listing/en-US.md`
- [x] Privacy policy: `store/PRIVACY_POLICY.md` – publish at a public URL (e.g. GitHub Pages or the raw/blob link) and paste it in Play Console

## Build (not yet done in the repo)
- [ ] Create an upload keystore (keep it out of git) and add a `release` signingConfig, supplied via env vars/secrets
- [ ] Build an Android App Bundle: `gradle bundleRelease`
- [ ] Release currently uses `isMinifyEnabled = false`; consider enabling R8 + shrinkResources
- [ ] `targetSdk` is 34; Play requires the latest target level for new apps (35 as of Aug 2025) – bump `compileSdk`/`targetSdk` and test
- [ ] Launcher icon is currently `ic_notification` (monochrome); add an adaptive launcher icon (`mipmap-anydpi-v26`) using the 512 icon art
- [ ] Bump `versionCode` for each upload
- [ ] `release.yml` only builds a debug APK; add a signed AAB step

## Play Console
- [ ] App content: privacy policy URL, ads = No, data safety = no data collected/shared (network requests go to Wikimedia), target audience 13+/all, content rating questionnaire, news app = No
- [ ] Notification permission: no special declaration needed
- [ ] New personal developer accounts: 12+ testers for 14 days of closed testing before production
- [ ] Pricing & distribution: Free, select countries
