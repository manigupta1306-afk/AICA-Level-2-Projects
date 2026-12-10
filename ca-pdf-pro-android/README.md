# CA PDF Pro for Android

This Android source preview targets Android 8.0 and later. It uses Android's file picker and processes documents on the device. The app requests no internet or broad storage permission.

## PDF tools in this preview

- Preview pages from the first selected PDF.
- Extract, reorder or rotate selected pages into a new PDF. Enter `3,1-2` to export page 3 followed by pages 1 and 2.
- Add PDFs one by one to control their order, then merge the listed files.
- Export selectable text from the first PDF to TXT. Image-only scans require OCR, which this preview does not include.

Page changes refuse encrypted or digitally signed PDFs. Page extraction also refuses PDFs with interactive forms. Advanced desktop tools such as OCR, Excel conversion, redaction, DSC signing, compression and accounting extraction are pending.

## Build

Open this folder as an Android Studio project. Use JDK 17, Android SDK Platform 35 and Gradle 8.9. The first Gradle sync requires access to Google's Maven repository and Maven Central. With Gradle 8.9 available, run `gradle :app:assembleDebug` and locate `app/build/outputs/apk/debug/app-debug.apk`. The debug build is for testing.

This source was packaged in a workspace without Android build tools. Compilation and device testing are pending.

## Device checks

1. Open an unsigned three-page PDF and verify that Previous and Next show the right pages.
2. Select `3,1-2`, rotate right and save. Open the output and verify the order, rotation and original file.
3. Add a second PDF and merge. Check that both sets of pages are present in listed order.
4. Export a text PDF, check the TXT output and cancel a subsequent export.
5. Try an out-of-range selection and a signed or encrypted PDF. Confirm the relevant error appears and no result is saved.
6. Repeat the PDF operations in airplane mode using files stored on the device.
