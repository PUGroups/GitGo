<div align="center">

<img src="docs/logo.png" width="140" alt="GitGo">

# GitGo

**من ملف ZIP إلى GitHub... بلمسة واحدة، ومن هاتفك.**

*From ZIP to GitHub, right from your phone.*

`Kotlin` · `Jetpack Compose` · `Android 8+` · `العربية / English`

</div>

---

بلا حاسوب وبلا أوامر Git: اختر ملف مشروعك المضغوط، وحدّد المستودع، واضغط **ارفع الآن**.

## ✨ المميزات
- 🔄 **تحديث ذكي:** يرفع الملفات الجديدة والمتغيرة فقط ويحافظ على التاريخ
- ➕ **إضافة فقط** أو ⚡ **رفع إجباري** عند الحاجة
- 📎 **إضافة ملفات ومجلدات** إلى أي مسار، وحدها أو مع الـ ZIP
- 🔖 **إرسال التاغ وحده** أو مع الملفات، مع Release أو بدونه
- 📂 **إذن التخزين (اختياري):** لاختيار أي مجلد، ومنه Download، من متصفح داخل التطبيق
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
2. الاسم: GitGo، و Homepage و Callback URL: رابط مستودعك
3. فعّل **Enable Device Flow** ثم احفظ
4. انسخ **Client ID** (لا تحتاج Client Secret)

## 2. أضف الـ Client ID
في المستودع: Settings ← Secrets and variables ← Actions ← **Variables** ← `OAUTH_CLIENT_ID`
(أو اتركه واكتبه داخل التطبيق)

## 3. البناء
ارفع المشروع إلى الفرع `main`، ثم من تبويب Actions نزّل `GitGo-apk`.
دفع وسم مثل `v1.0.0` يرفق الـ APK بالإصدار.

## 4. مفتاح التوقيع
المفتاح ثابت ومضمّن في `.github/workflows/build.yml`، فلا يلزم أي إعداد، والتحديثات تُثبَّت فوق النسخة السابقة.
**تنبيه:** المفتاح علني، ويمكن لأي شخص توقيع APK به. ثبّت فقط النسخ المنزّلة من إصدارات المستودع الرسمي.

ملاحظة: رفع ملف `.github/workflows` يحتاج توكن بصلاحية `workflow`.


أيقونات الواجهة من [GitHub Octicons](https://github.com/primer/octicons) (رخصة MIT، انظر `docs/OCTICONS-LICENSE.txt`). شعار GitHub علامة تجارية لـ GitHub.

## 📄 الترخيص

[Apache License 2.0](LICENSE): يمكنك استخدام المشروع وتعديله ونشره، بشرط إرفاق الترخيص والإبقاء على حقوق النشر ومحتوى ملف [NOTICE](NOTICE) الذي يذكر المصدر.

GitGo تطبيق مستقل، غير تابع لـ GitHub ولا معتمد منها.

## ☕ اشترِ لي قهوة / Buy me a coffee

| الطريقة | الشبكة | العنوان |
|---|---|---|
| RedotPay ID | - | `1835444852` |
| RedotPay USDT | Tron (TRC20) | `TFnaGWKEeWD4hdv1XdWM3WghK7pAdvQg7h` |
| RedotPay USDT | Solana | `GmwAUcoYB8QZ14TUx6LaywZ6Z81ZjeZBs9k2VhXqovoU` |
| Binance UID | - | `842507616` |
| Binance USDT | TON | `UQA02pjpMsdX6sHBt5XjocTp_EL5Km1V2bKJ-KUD1Rcz-g-J` |
| Binance USDT | Solana | `6uk8Vx39RK7piSmfuskP7qRQ42LZytoAjfkkDrv747Gp` |

أرسل USDT على الشبكة المذكورة فقط.
