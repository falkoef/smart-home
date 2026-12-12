---
name: ui-video
description: Make an mp4 that shows an animation or a flow of the smart-home app (page transitions, clock roll, screen saver exits, a new animation) before merging. Use when the user asks for a video, סרטון or הקלטה of a UI change.
---

# סרטון של שינוי UI

הסרטון הוא רינדור של Robolectric עם נתוני דמה, לא הקלטה מהטאבלט. אומרים את זה למשתמש.

## קיימים כבר
- `tools/screenshot/transition-video.sh [out.mp4]`: מעברי דפים (פתיחה מימין לשמאל, סגירה משמאל לימין).
- `tools/screenshot/motion-video.sh [out.mp4]`: גלגול ספרות השעון ויציאות משומר המסך.
- `tools/screenshot/within-video.sh [out.mp4]`: מעברים בתוך לוח השנה (יום, שבוע, חודש) ובתפריט בית ספר (ימים).

## סרטון חדש
1. בודקים ב-`ShotTest.java` את `transitionVideoFrames` ו-`motionVideoFrames` כדוגמה. הבדיקה:
   - מדלגת על עצמה בלי משתנה סביבה: `Assume.assumeTrue("X=1 only", "1".equals(System.getenv("X")))`;
   - כותבת `m0000.png`, `m0001.png`… ל-`<shot.dir>/<שם תיקייה>` בעזרת `frame(...)` ו-`hold(...)`;
   - מקדמת את האנימציה בעצמה: מוציאה ממחלקת האנימציה פונקציה של התקדמות (`setProgress(p)`, `exitFrame(i, p)`) וקוראת לה בכל פריים, כך שהסרטון מריץ את הקוד האמיתי. מקפיאים את הטיימר (`freeze()`).
   - מציירת את `findViewById(android.R.id.content)` ולא את `root`, כדי ששכבות על המסך ייכנסו לפריימים.
2. מריצים: `tools/screenshot/video.sh <שם-בדיקה> <משתנה-סביבה> <שם-תיקייה> out.mp4`. (סקריפט עטיפה קצר כמו `transition-video.sh` נוח לשימוש חוזר.)
3. מסתכלים על פריימים אמצעיים (`ffmpeg -i a.png -i b.png -filter_complex vstack v.png`) ובודקים כיוון, חיתוך ועברית, לפני ששולחים.
4. שולחים את ה-mp4 עם `SendUserFile` (קובץ ב-scratchpad, נתיב מלא), ומציינים אילו מעברים מופיעים.
5. לא ממזגים ל-`main` לפני שהמשתמש אישר את הסרטון.

## הערות
- לא מריצים במקביל ל-`build.sh` או ל-`run.sh`. הרצה לוקחת כ-2 דקות.
- `run.sh` נכשל בסוף ב-`ls` כשאין PNG, וזה תקין. `video.sh` בודק את הפריימים.
- הוספת בדיקה ל-`ShotTest` לא משנה את הצילומים הרגילים.
