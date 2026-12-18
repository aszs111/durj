# دُرج — مدير الملفات

تطبيق أندرويد (Kotlin + Jetpack Compose) بخط المركزي.

## الأقسام
- **الملفات:** فرز بالاسم والحجم والنوع والتاريخ، وتصفية حسب النوع، وبحث بالاسم، وبحث ذكي (على الجهاز أو عبر Gemini).
- **المكررات:** كشف بالمحتوى (بصمة SHA-256) أو بالاسم والحجم أو الصور المتشابهة، مع تحديد تلقائي يُبقي الأقدم أو الأحدث أو أقصر مسار أو الأكبر.
- **الصور:** فرز حسب التاريخ والمكان (من موقع التصوير) والأشخاص (وسم يدوي + كشف الوجوه)، وتذكير أسبوعي حسب شروط.
- **النقل:** مشاركة بالواي فاي للحاسب والتلفزيون والجوالات (بمتصفح + رمز دخول)، وإرسال مباشر بالبلوتوث.
- **الأدوات:** صحة الجوال، والأمان وكشف التجسس، وفحص الأكواد وملفات APK، وسلة المحذوفات، والإعدادات.
- **نافذة الملف الجديد:** تظهر فور تنزيل أي ملف، ومعها كل الإجراءات.
- **التحديد بالسحب:** اضغط مطولًا على ملف ثم مرّر إصبعك فوق الملفات.

## البناء
كل دفعة (push) تبني APK عبر GitHub Actions، وتجده في تبويب Actions ← آخر تشغيل ← Artifacts ← `durj-apk`.
يُنزّل البناء خط المركزي وقائمة برامج التجسس المعروفة (AssoEchap/stalkerware-indicators) تلقائيًا.

## ربط Dropbox (مرة واحدة)
1. أنشئ تطبيقًا: https://www.dropbox.com/developers/apps/create ← Scoped access ← Full Dropbox.
2. في تبويب Permissions فعّل: `files.metadata.read` و`files.content.read` و`files.content.write` ثم Submit.
3. في تبويب Settings أضف Redirect URI: `http://localhost:53682/dropbox` وانسخ App key.
4. في دُرج: الملفات ← Dropbox ← الصق App key ← ربط.

## ربط Google Drive (مرة واحدة)
1. فعّل Drive API: https://console.cloud.google.com/apis/library/drive.googleapis.com
2. شاشة الموافقة: https://console.cloud.google.com/auth/branding ثم أضف بريدك مستخدمًا تجريبيًا: https://console.cloud.google.com/auth/audience
3. أنشئ عميل OAuth من نوع Android: https://console.cloud.google.com/auth/clients/create
   - Package name: `com.aszs111.durj`
   - SHA-1: بصمة مفتاح التوقيع الثابت (السر DURJ_KEYSTORE).
4. في دُرج: الملفات ← Google Drive ← ربط.
