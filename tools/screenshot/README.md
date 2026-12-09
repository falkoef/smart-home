# צילום מסך של שינויי UI

מרנדר את המסך הראשי של האפליקציה ל-PNG בלי אמולטור ובלי מכשיר, עם Robolectric ונתוני דמה קבועים
(אין רשת ואין סודות): חמישה אריחים (סלון ושולחן מטבח דולקים), מזגן דולק ב-24° במצב חימום, וגשם בפתח תקווה.

## הרצה

```bash
export ANDROID_HOME=/opt/android-sdk   # כמו ב-build.sh
tools/screenshot/run.sh [תיקיית-פלט]    # ברירת מחדל: tools/screenshot/target/shots
```

- `tablet8.png`: טאבלט 8 אינץ' לרוחב, 960×520dp (1920×1040 פיקסל). זה הצילום שבודקים.
- `phone.png`: טלפון לאורך, לבדיקה שהפריסה הצרה (אותו קוד) לא נשברה.
- `saver_tablet8.png`, `saver_phone.png`: שומר המסך על "תמונה" מצוירת (לא תמונה אמיתית).
- `saver_shabbat_tablet8.png`, `saver_shabbat_phone.png`: שומר המסך ביום שבת (זמן קבוע: שבת 12.12.2026, 15:42), עם זמן צאת השבת מתחת לשעון (מוצג מ-00:00 ביום שבת).
- `saver_shabbat_out_tablet8.png`, `saver_shabbat_out_phone.png`: אותו דבר בשבת 17:35, עד חצי שעה אחרי צאת השבת: "השבת יצאה". אחרי זה הטקסט נעלם.
- `saver_friday_*`: שומר המסך ביום שישי 11.12.2026, 14:00: "כניסת שבת" ו"שקיעה". `saver_chag_*`: יום ראשון של פסח (22.4.2027): "צאת החג".
- `saver_portrait_photo_tablet8.png`: שומר המסך בטאבלט עם תמונה לאורך: היא מוצגת בזום 150% (נחתכת קצת למעלה ולמטה).
- `holiday_*`: מצב חג ב-2.9.2026 (עשרה ימים לפני ראש השנה): התפריט (`holiday_menu_*`, גם במצב ממתין, שגיאה וערכה בהירה), בחירת האוטומציות, התצוגה המקדימה לפני יצירה, דיאלוג שגיאה, אישור מחיקה, וכפתור מצב חג בכל מצביו (`holiday_pill_*`). הפופאפ הוא שכבה בתוך המסך הראשי, אז הוא נראה בצילום.
- `skeleton_*`: פתיחה קרה לפני שהמידע הגיע: כרטיסי שלד מהבהבים לאריחים (לפי מספר האריחים השמור), למזג האוויר, לחיישן, ולערכים של המזגן והשואב (`skeleton_light_*` בערכה הבהירה). הצילום סטטי ולכן לא מראה את ההבהוב.
- `settings_saver.png`: מסך ההגדרות, בכרטיס של שומר המסך.

ההרצה הראשונה מורידה כ-300MB (Robolectric ו-android-all) ל-`~/.cache/smarthome-shots`. הקבצים האלה לא ב-repo
(גדולים מדי ל-GitHub, ו-jar כבר דחוס אז זיפ לא עוזר), ו-`prefetch.sh` מוריד אותם, עם ניסיונות חוזרים ומראות כש-Maven Central מחזיר 429.
הרצה מלאה עם מטמון חם לוקחת כ-30 שניות.

### הרצה חלקית, הכנה מראש ועזרים

```bash
SHOT_TEST='ShotTest#saverHanukkah*' tools/screenshot/run.sh   # רק הבדיקות שמתאימות (תחביר mvn -Dtest), כ-12 שניות
PREFETCH_WARM=1 tools/screenshot/prefetch.sh                  # רק הכנה: משאבים, jars, והרצת בדיקה אחת שמחממת את Maven
tools/screenshot/montage.sh out.png [-c x,y,w,h] קבצים...      # פס חתוך מכל צילום, בתמונה אחת (ברירת מחדל: פס עליון של טאבלט)
tools/check.sh                                                # בדיקות לוגיקה + build.sh במקביל, ואחר כך הצילומים
```

- `run.sh` קורא ל-`prefetch.sh` בעצמו. בסביבת הענן מגדירים אותו גם ב-setup script, כדי שהסשן יתחיל עם הכול מוכן.
- קבצי PNG מהרצות קודמות נשארים בתיקיית הפלט, אז אחרי הרצה חלקית יש בה גם קבצים ישנים.
- כשכשל ב-Maven הוא 429 או כשל בהורדה, `run.sh` מנסה שוב עד 3 פעמים. כשל בבדיקה עצמה לא נוסה שוב.

## סרטון של אדי המזגן

```bash
SHOT_VIDEO=/tmp/frames tools/screenshot/run.sh            # 180 פריימים: רשת 3×3 של כרטיס המזגן (מצב × מהירות)
SHOT_VIDEO=/tmp/frames SHOT_VIDEO_THEME=light tools/screenshot/run.sh   # אותו דבר בערכה הבהירה
ffmpeg -framerate 30 -i /tmp/frames/f%04d.png -vf scale=1400:-2 -c:v libx264 -pix_fmt yuv420p ac.mp4
```

בלי `SHOT_VIDEO` הבדיקה `acVideo` מדולגת.

## סרטון "לילה טוב"

```bash
SHOT_VIDEO_GN=/tmp/gn tools/screenshot/run.sh                         # 150 פריימים (5 שניות ב-30fps), טאבלט 8"
SHOT_VIDEO_GN=/tmp/gnp SHOT_VIDEO_GN_PHONE=1 tools/screenshot/run.sh  # אותו דבר בטלפון
ffmpeg -framerate 30 -i /tmp/gn/f%04d.png -vf scale=1280:-2 -c:v libx264 -pix_fmt yuv420p goodnight.mp4
```

האנימציה (`GoodnightView`) מצוירת מעל המסך הראשי עם נתוני הדמה. בלי `SHOT_VIDEO_GN` הבדיקה מדולגת.
חומרי הגלם של הגרסה הנוכחית (סרטונים ומאסטר ללא אובדן) שמורים ב-`media/goodnight/`.

## מה לדעת

- זה רינדור של הקוד האמיתי (`MainActivity`) ולא צילום מהטאבלט: גופנים ופיקסלים יכולים להיות קצת שונים.
- השעה והתאריך הם של הרגע (השעון חי), לא קבועים.
- `ShotTest.fixHs` עוקף באג של Robolectric שבו טקסט ממורכז בשורה אחת לא נראה. במכשיר אמיתי אין בעיה כזאת.
- כדי לצלם מצב אחר (למשל מזגן כבוי, מסך הגדרות), משנים את נתוני הדמה ב-`ShotTest.java`.
- הקבצים שנוצרים (`target/`, `src/test/resources/`) ב-`.gitignore`. לא מכניסים לכאן מפתחות או נתונים אמיתיים.
- `tools/screenshot/news-video.sh [out.mp4]`: סרטון של 14 שניות של שומר המסך עם מעבר בין שלושה מבזקים (צריך ffmpeg).
- `tools/screenshot/motion-video.sh [out.mp4]`: סרטון של גלגול ספרות השעון (דשבורד ושומר מסך) ושמונה היציאות משומר המסך (צריך ffmpeg).
- `tools/screenshot/transition-video.sh [out.mp4]`: סרטון של מעברי הדפים (דשבורד, הגדרות, עמוד הגדרות, לוח שנה, תפריט בית ספר): פתיחה מימין לשמאל וסגירה משמאל לימין (צריך ffmpeg).
