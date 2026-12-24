# خريطة المشروع

عارض PDF لأندرويد (Kotlin وCompose، ومبني على GrapheneOS PDF Viewer) مع أدوات مذاكرة وذكاء محلي. بلا إذن إنترنت: كل ما يحتاجه التطبيق يأتي داخل ملف APK أو من تخزين الهاتف.

| المكان | ما فيه |
|---|---|
| `viewer/js/index.js` | تحميل pdf.js والصفحات والتكبير والتدوير |
| `viewer/js/textlayer.js` و`text.js` | ترتيب النص العربي كلمةً كلمةً بترتيب القراءة، والتحديد والبحث يعتمدان عليه |
| `viewer/js/selection.js` و`marks.js` و`annotations.js` | لون التحديد، والتظليل، والجملة المقروءة |
| `pdfjs_patch.js` و`process_static.js` | تعديل pdf.js عند البناء (حرف «لا» المدمج)، والتجميع إلى `app/src/*/assets/viewer` |
| `app/src/main/java/.../PdfViewerScreen.kt` | شاشة العارض |
| `.../ai/Voice.kt` و`NeuralVoice.kt` و`VoiceChoice.kt` و`VoiceMenu.kt` و`SpokenText.kt` | القراءة بصوت عالٍ: اختيار الصوت، والصوت الطبيعي، وتحويل الأرقام والوحدات إلى كلمات |
| `.../study/` و`.../search/` و`.../library/` | المذاكرة ووضع الاستماع، والبحث، والمكتبة |

## الفحص

- `npx vitest run` ثم `npx eslint .`
- `./gradlew build` (يشمل اختبارات `app/src/test` وlint)، و`./gradlew connectedCheck` على محاكي.

## قرارات ودروس

- الصوت الطبيعي (Supertonic 3) ينزّله `fetchNaturalVoice` عند البناء ويتحقق من بصمته، ولا يُحفظ في المستودع.
- `sherpa-onnx` ثابت على 1.13.8 لأنه آخر إصدار فيه espeak-ng الذي تحتاجه أصوات Piper.
- مستقبل عينات الصوت `SamplesCallback` صنف وليس lambda: المكتبة الأصلية تبحث عن دالته بالاسم، والـ lambda تُغلق التطبيق.
- لا تسرّع الصوت الطبيعي من النموذج، فالكلمات تتشوه. السرعة تُضبط عند التشغيل.
- لكل صفحة عنصر `.page` فيه لوحة وطبقة نص. اختبارات المحاكي تعتمد على هذه العناصر، فعدّلها معها.
- خط اليد: العارض قد لا يملك كل المحفوظ من الصفحة، فيُدمج ما غيّره فقط (`NotesController.setInk`)، والقلم ينتظر فتح ملاحظات الملف (`PdfViewModel.identifying`).
- الدمج في الفرع الرئيسي يعيد بناء إصدار `latest-debug` تلقائيًا.
