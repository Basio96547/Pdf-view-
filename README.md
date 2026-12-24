Simple Android PDF viewer based on pdf.js and content providers. The app
doesn't require any permissions. The PDF stream is fed into the sandboxed
WebView without giving it access to the network, files, content providers or
any other data.

Content-Security-Policy is used to enforce that the JavaScript and styling
properties within the WebView are entirely static content from the APK assets
along with blocking custom fonts since pdf.js handles rendering those itself.

It reuses the hardened Chromium rendering stack while only exposing a tiny
subset of the attack surface compared to actual web content. The PDF rendering
code itself is memory safe with dynamic code evaluation disabled, and even if
an attacker did gain code execution by exploiting the underlying web rendering
engine, they're within the Chromium renderer sandbox with less access than it
would have within the browser.

## Tests

### Android instrumentation tests

Requires a connected device or running emulator.

```sh
./gradlew connectedAndroidTest
```

To run a single test:

```sh
./gradlew connectedAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=app.grapheneos.pdfviewer.test.PdfViewerLaunchTest
```

### JavaScript unit tests

Requires Node.js 24+. Make sure modules are installed:

```sh
npm install
```

Run the tests:

```sh
npm test
```

## Fork changes

- **Library home screen**: the launcher lists every PDF on the phone (via MediaStore) with a search bar
  and sorting by recent / name / size. On Android 11+ it asks for "All files access" so that documents
  can be listed; on older versions it asks for the regular storage permission. Files can still be opened
  with the system file picker without any permission.
- **Paper reading mode** (`viewer/js/paper.js`): white becomes a sheet of book paper and black becomes
  soft ink (12.6:1), with fibres lit from the top left at one texel per screen pixel, fixed to the page.
  Choose *Paper*, *Warm paper (night)*, which is darker and warmer (9:1), or *Original (white)* from the
  viewer menu under *Reading mode*; a new choice soaks into the page once from the menu button (at once
  when the phone is set to less motion). The texture can be smooth, normal or strong; its relief stays
  under 2 % RMS. Only the view changes: shared and exported PDFs and the pictures sent to OCR and the
  assistant keep the original pages.
- **Page follows the room's light** (`PaperLight.kt`, off by default, only on phones with a light sensor):
  in the paper modes the screen brightness follows the light sensor, slowly and only for lasting changes,
  with at most a dim page from 20:00 to 06:00. Android does not tell apps how bright a screen really is,
  so a usual panel is assumed and a *Darker / Lighter* slider corrects it. Leaving the app or the mode
  gives the brightness back to the phone. It needs no permission. Not tried on a phone yet.
- **Text size on this page**: the *Reading mode* dialog says whether the text is small at the current zoom
  (small letters under 6.4 dp, worked out from the PDF's own text) and offers one button that enlarges it.
- **On-device AI assistant** (`app/src/main/java/app/grapheneos/pdfviewer/ai`): install a LiteRT-LM model
  (`.litertlm`, for example Gemma 3n) or a GGUF model run with llama.cpp (`.gguf`, for example Qwen3) from
  the phone's storage and use it offline to summarize, explain, simplify or
  translate (Arabic ↔ English) the page, a selection or the whole document, build mind maps, generate
  multiple-choice quizzes and flashcards reviewed with spaced repetition (FSRS), and describe pictures and
  charts (multimodal models). Long documents are condensed piece by piece to fit the model. Pages and
  answers can be read aloud (TTS) and questions dictated: with an installed Whisper model (ggml `.bin`,
  run with whisper.cpp) or the phone's recognizer (on-device on Android 12+). Long-pressing text shows a
  glass menu with Summarize, Explain, Read aloud, Simplify and Translate first.
- **Native code** (`app/src/main/cpp`): Gradle fetches llama.cpp and whisper.cpp at pinned commits and
  CMake builds them as shared libraries around one ggml, following llama.cpp's Android example. On arm64
  ggml ships one CPU library per ARM generation (dot product, FP16, i8mm, SVE2, SME, with KleidiAI
  kernels) and loads the fastest one the phone supports at run time. `llm_engine.cpp` keeps the model's
  cache between questions (only the new part of a prompt is processed), stores it in 8 bits when flash
  attention is available, uses the model's own chat template, and runs on the phone's fast cores.
  On arm64 it also builds llama.cpp's OpenCL backend (Adreno-optimised kernels): GGUF and LiteRT-LM
  models run on the GPU when the phone has a usable OpenCL driver and fall back to the CPU otherwise
  (switch in the AI panel). On the GPU the prompt is processed in small steps and only half the fast
  cores are used, so the GPU still has room to draw the screen and scrolling stays smooth.
  A GPU usage limit (50–100%, 85% by default) idles the GPU between steps so it keeps lower clocks.
  *Sleep mode* takes an idle model out of memory after a quiet minute and loads it again on the next
  question, so it only runs while answering. The context is 8K, 16K or 32K tokens (32K by default,
  halved automatically when memory is short), and the text sent to the model grows with it.
  The JNI glue is `llm_jni.cpp` and `whisper_bridge.cpp`.
- **Full screen and margins**: tapping the page hides the toolbar and the system bars; *Trim white margins*
  under *Reading mode* crops empty page edges so the content fills the screen (`viewer/js/trim.js`).
- **Text inside pictures (OCR)**: *Select text in pictures (OCR)* in the viewer menu runs Tesseract
  (Arabic + English, bundled `tessdata_fast` files, Apache-2.0) on the page and lays the recognized lines
  over it as invisible text, so it can be selected, copied, explained or translated like normal PDF text.
- **Study tools** (`study/`, `search/`, `viewer/js/annotations.js`):
  - Highlights and notes from the selection menu, and handwriting with the S Pen (pen, highlighter,
    eraser; a finger still scrolls, the pen's button erases). They are stored per document in PDF units,
    so they stay in place at any zoom. *My notes* lists them by page and shares them as Markdown.
  - Questions about the whole lecture are answered from the best matching pages (BM25) and cite them;
    the cited pages open with one tap.
  - Search inside every PDF from the library search bar (SQLite FTS4 with Arabic normalization). Newer
    Android versions index the library in the background; elsewhere a lecture is indexed when first read.
  - Listen mode reads the lecture aloud page after page with the screen off, marks the sentence being
    read and offers speeds from 0.75× to 2×.
  - The reader opens where you stopped; the library shows how far each lecture has been read.
  - A quiz question answered wrongly becomes a flashcard. Daily review reminder, a home screen widget
    with the cards due, a JSON backup / restore of cards, notes and progress.
- **Subjects and exams** (library menu → *My subjects*): group a course's lectures, search and ask across all of
  them, analyze past-exam questions (typed or photographed) to find the answering pages and the most asked ones,
  sit a timed practice exam from the saved quiz questions, and follow a daily plan until the exam date.
- **Pharmacy helpers:** *Drug cards* in the AI panel (class, mechanism, uses, adverse effects and interactions with
  the page number, to be checked against it) and *Hide parts to memorize* in the viewer menu for picture cards.
- **Also:** search inside the open lecture, card management, saved answers, export of a PDF with highlights and
  ink, and keep screen on.
- **Natural voice**: *Read aloud* and listen mode speak Arabic and English with a voice close to a human one,
  fully offline: [Supertonic 3](https://huggingface.co/Supertone/supertonic-3) (OpenRAIL-M, its licence is in
  `app/src/main/assets/natural-voice-LICENSE.txt`), downloaded and checked at build time and packed in the APK.
  The voice menu, in the assistant's model list and on the listen bar, offers a woman's and a man's voice and
  every speech engine of the phone, such as Samsung's. Numbers, units and Greek letters are read as Arabic words.
- **Installable neural voice**: reading aloud and listen mode can use a Piper / VITS voice installed
  from the phone's storage (a sherpa-onnx voice archive, `.tar.bz2` or `.zip`), run fully offline with
  [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) 1.13.8 (Apache-2.0, the last release with espeak-ng).
  Saudi Arabic voices: `vits-piper-ar_JO-SA_miro_V2-high.tar.bz2`, `vits-piper-ar_JO-SA_miro-high.tar.bz2`
  and `vits-piper-ar_JO-SA_dii-high.tar.bz2` from its
  [tts-models release](https://github.com/k2-fsa/sherpa-onnx/releases/tag/tts-models). The voice reads
  text in its own language; other text keeps the phone's voice. When a language model is loaded,
  it adds tashkeel (diacritics) to Arabic sentences before the voice reads them, which fixes most
  mispronunciations; the result is used only if its letters match the original. This can be turned off.
- **App icon**: made from the project logo, with a monochrome version for themed icons.
- **APK builds**: the `Build APK` workflow uploads an installable debug APK as a workflow artifact.
