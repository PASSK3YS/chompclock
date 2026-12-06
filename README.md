# Chomp Clock

Personal Android fasting timer, weight and meal log. The app keeps your records on the phone and can export or restore a JSON backup. Manual entries work offline. If you scan a food barcode, the barcode is looked up online with Open Food Facts; only the barcode is sent. Results may be incomplete or wrong, so check the package label before logging. Daily calorie targets are optional and manually set; the app does not prescribe a calorie intake.

Build in Android Studio with JDK 17, Gradle 8.9 and Android SDK 35, or run `gradle :app:assembleDebug`. Test APKs are available in this private repo’s Releases. If Android refuses an update due to test signing, export a backup before uninstalling. Never commit personal backups.
