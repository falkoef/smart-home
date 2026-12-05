# הבית החכם (שלב 1)

אפליקציית אנדרואיד לשליטה במכשירי Tuya / Smart Life דרך Tuya Cloud, בלי שרת בבית.

מה יש כרגע:
- כל המכשירים בחשבון Smart Life, מחולקים לפי החדרים שהוגדרו באפליקציית Smart Life
- הדלקה וכיבוי של כל מתג (גם מתגים כפולים ומשולשים)
- מצב מחובר / לא מחובר
- רענון ידני וגם בכל פתיחה של האפליקציה

## הורדה והתקנה

בכל דחיפה לתיקייה `smart-home/` נבנה APK חדש. הקישור הקבוע לגרסה האחרונה:

**https://github.com/FalkowitzE/tools/releases/download/smart-home-latest/SmartHome.apk**

ה-repo פרטי, ולכן צריך להיות מחוברים ל-GitHub בדפדפן של הטאבלט.
פותחים את הקובץ שירד ומאשרים "התקנה ממקורות לא ידועים".
גרסאות חדשות מותקנות מעל הישנה, כי כל הבניות חתומות באותו מפתח (`debug.keystore`).

## הגדרה חד-פעמית ב-Tuya (כ-10 דקות)

1. נרשמים ב-**https://iot.tuya.com** (חינם).
2. **Cloud ← Development ← Create Cloud Project**
   - Industry: Smart Home, Development Method: Smart Home
   - **Data Center: Central Europe** (חשבונות Smart Life מישראל נמצאים בדרך כלל שם)
   - בחלון ה-API משאירים את מה שמסומן, ובמיוחד **IoT Core** ו-**Authorization Token Management**.
3. בפרויקט: **Devices ← Link App Account ← Add App Account**, ואז סורקים את ה-QR מאפליקציית Smart Life
   (Me ← סמל הסריקה למעלה). המכשירים מופיעים ברשימה.
4. ב-**Overview** מעתיקים את **Access ID/Client ID** ואת **Access Secret/Client Secret**.
5. באפליקציה: מסך ההגדרות ← מדביקים את שני הערכים ← בוחרים את אותו אזור נתונים ← "שמירה ובדיקת חיבור".

תוקף המנוי החינמי ל-IoT Core מוגבל (בדרך כלל חודש). כשהוא נגמר, מאריכים אותו בחינם ב-Cloud ← Cloud Services ← IoT Core.

### שגיאות נפוצות
| מה רואים | מה עושים |
|---|---|
| 1004, החתימה נדחתה | ה-Access Secret שגוי |
| 1005 / 2009 | ה-Access ID שגוי, או שנבחר אזור נתונים אחר מזה של הפרויקט |
| 28841105 ודומות | חסר API בפרויקט: Service API ← מוסיפים IoT Core |
| "לא נמצאו מכשירים" | חשבון Smart Life לא מקושר (שלב 3), או שאזור הנתונים לא תואם |

## אבטחה
ה-Access Secret נשמר רק במכשיר, **מוצפן ב-AES-256-GCM** עם מפתח שנמצא ב-Android Keystore (מגובה חומרה במכשירים שתומכים בכך). המפתח לא יוצא מה-Keystore, ולכן עותק של קבצי האפליקציה לא מספיק כדי לקרוא את הסוד. הגיבוי כבוי, והסוד לא נמצא בקוד ולא ב-repo.
גרסאות ישנות שמרו אותו בטקסט גלוי: בהפעלה הראשונה אחרי העדכון הוא מוצפן אוטומטית והעותק הגלוי נמחק.
אם המפתח אבד (שחזור מכשיר או איפוס), האפליקציה מבקשת להזין את הסוד מחדש. היא אף פעם לא חוזרת לשמירה בטקסט גלוי.
הסוד לא מוצג שוב במסך ההגדרות. משאירים את השדה ריק כדי לשמור את הקיים.

מה שעדיין חשוף: מי שמחזיק את הטאבלט **פתוח** יכול להשתמש באפליקציה. מומלץ נעילת מסך. מי שמחזיק את הסוד יכול לשלוט בכל המכשירים בבית, אז לא משתפים אותו.

## מבנה
- `src/com/elchanan/smarthome/TuyaClient.java` - חתימת בקשות (HMAC-SHA256), טוקן, רשימת מכשירים, חדרים, שליחת פקודות
- `src/com/elchanan/smarthome/SecretStore.java` - הצפנת הסוד ב-Android Keystore
- `src/com/elchanan/smarthome/Device.java` - מכשיר ומתגיו (`switch`, `switch_1..N`, `switch_led`, `switch_usbN`)
- `src/com/elchanan/smarthome/MainActivity.java` - המסך הראשי ומסך ההגדרות
- `build.sh` - בנייה בלי Gradle

## בנייה מקומית
צריך JDK 17 ו-Android SDK עם `platforms;android-34` ו-`build-tools;35.0.0`, וגם `zip`.
```
export ANDROID_HOME=~/Android/Sdk
./build.sh            # out/SmartHome.apk
```
