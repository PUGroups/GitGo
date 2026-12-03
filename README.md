<div align="center">

<img src="docs/logo.png" width="140" alt="Git Pusher">

# Git Pusher

**من ملف ZIP إلى GitHub... بلمسة واحدة، ومن هاتفك.**

*From ZIP to GitHub, right from your phone.*

`Kotlin` · `Jetpack Compose` · `Android 8+` · `العربية / English`

</div>

---

بلا حاسوب وبلا أوامر Git: اختر ملف مشروعك المضغوط، وحدّد المستودع، واضغط **ارفع الآن**.

## ✨ المميزات
- 🔄 **تحديث ذكي:** يرفع الملفات الجديدة والمتغيرة فقط ويحافظ على التاريخ
- ➕ **إضافة فقط** أو ⚡ **رفع إجباري** عند الحاجة
- 👀 **معاينة** التغييرات قبل رفعها
- 🏷️ **إصدارات:** وسم وعنوان ووصف، مع خيار المسودة والإصدار التجريبي
- 📦 إنشاء مستودع جديد، عام أو خاص
- 🔐 **دخول آمن** عبر صفحة GitHub، دون أن يرى التطبيق كلمة مرورك
- 🧹 يتجاهل `node_modules` و`.git` والملفات الزائدة تلقائيًا

## 🇬🇧 English
Push a zipped project to GitHub from your Android phone: smart updates, change preview, releases with tags and notes, new repository creation, and sign-in through GitHub's own page.

---

# 🛠️ الإعداد

## 1. أنشئ OAuth App (مرة واحدة)
1. GitHub ← Settings ← Developer settings ← OAuth Apps ← New OAuth App
2. الاسم: Git Pusher، و Homepage و Callback URL: رابط مستودعك
3. فعّل **Enable Device Flow** ثم احفظ
4. انسخ **Client ID** (لا تحتاج Client Secret)

## 2. أضف الـ Client ID
في المستودع: Settings ← Secrets and variables ← Actions ← **Variables** ← `OAUTH_CLIENT_ID`
(أو اتركه واكتبه داخل التطبيق)

## 3. البناء
ارفع المشروع إلى الفرع `main`، ثم من تبويب Actions نزّل `GitPusher-apk`.
دفع وسم مثل `v1.0.0` يرفق الـ APK بالإصدار.

## 4. مفتاح التوقيع (مرة واحدة)
يلزم سرّان في المستودع: `KEYSTORE_BASE64` (ملف PKCS12 بالاسم المستعار `gitpusher`) و`KEYSTORE_PASSWORD`.
احتفظ بنسخة من المفتاح وكلمة مروره: بضياعه لا يمكن تحديث التطبيق المثبت. لا ترفعه إلى المستودع.

ملاحظة: رفع ملف `.github/workflows` يحتاج توكن بصلاحية `workflow`.
