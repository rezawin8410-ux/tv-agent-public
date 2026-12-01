# TV Agent + AI Hub — عمومی

مرورگر اندرویدی **TV Agent** (جاوا، بدون Gradle، سبک) که در آن **AI Hub**
(اپ کاتلین/Compose برای چند دستیار هوش مصنوعی در یک رابط تبی) ادغام شده است.
بخش **About** در AI Hub عمداً حذف شده و جایی در برنامه نمایش داده نمی‌شود.

## دانلود

از صفحهٔ [Releases](../../releases) فایل APK را بگیرید.

| نسخه | بسته | حجم | چه چیزی |
|---|---|---|---|
| v3.8 (۱۶) | `TV-Browser-AIHub-v3.8-16.apk` | ۱۹MB | مرورگر + AI Hub + ترجمه |
| v3.8 (۱۶) | `TV-Agent-v3.8-16.apk` | ۱۵۵KB | فقط مرورگر (بدون AI Hub) |

همیشه `SHA256SUMS` را کنار APK چک کنید:

```sh
sha256sum -c SHA256SUMS
```

## چه چیزی داخل است

**TV Agent (جاوا)**
- مرورگر با تب، حالت split (چارت + صرافی)، نشانک/تاریخچه/دانلود
- پل HTTP روی لوپ‌بک با توکن + جفت‌شدن یک‌بارمصرف، توکن جدا برای `/eval`، سندباکس eval
- پل MCP (JSON-RPC) با ۱۹ ابزار: `tv_goto`, `tv_read`, `tv_click`, `tv_type`,
  `tv_translate`, `tv_uitree`, …
- ترجمه: منوی ۱۲ زبانه، ترجمهٔ درون‌صفحه (gtx → MyMemory، هر دو بدون کلید)،
  ترجمهٔ متن انتخاب‌شده
- نقش **مرورگر پیش‌فرض** اندروید (فیلتر `http/https` + `APP_BROWSER` + `WEB_SEARCH`)
- خواندن درخت UI با AccessibilityService (`/uitree`)

**AI Hub (کاتلین/Compose)** — از [SilentCoderHere/aihub](https://github.com/SilentCoderHere/aihub)
در کامیت `38d9632` — رابط تبی چند دستیار، مدیریت سرویس‌ها، تزریق JS سفارشی،
مدیریت دانلود. بدون بخش About.

## ساخت از سورس

ساخت در GitHub Actions انجام می‌شود چون به Gradle + Kotlin + Compose نیاز دارد:

```sh
# ۱) کلون AI Hub روی کامیت پین‌شده
git clone https://github.com/SilentCoderHere/aihub third_party/aihub-src
git -C third_party/aihub-src checkout 38d9632a129313d4f7f7008eb59a1cfe0a6a4661

# ۲) ساخت پروژهٔ دو‌ماژولی (app = جاوا، aihub = library)
python3 tools/merge_aihub.py --aihub third_party/aihub-src --out merged

# ۳) بیلد
cd merged && gradle :app:assembleRelease
```

`.github/workflows/merged-apk.yml` همین مسیر را کامل اجرا می‌کند.

## مجوز

- **AI Hub**: GPL-3.0 © SilentCoderHere
- کد TV Agent در این مخزن نیز به همین دلیل تحت **GPL-3.0** منتشر می‌شود (فایل `LICENSE`).

کلید امضای APK‌های منتشرشده در این مخزن **نیست** (عمداً)؛ برای بیلد خودتان
`TV_KS_PASS` را تنظیم کنید و کلید خودتان را بگذارید.
