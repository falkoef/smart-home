# חומרי הגלם של אנימציית "לילה טוב"

רינדור של `GoodnightView` עם נתוני הדמה של כלי הצילום (לא צילום מהטאבלט). 5 שניות, 30 פריימים בשנייה.

- `goodnight_tablet.mp4`, `goodnight_phone.mp4`: הסרטונים לצפייה (עם שנייה של מסך שחור בסוף, כמו במכשיר).
- `goodnight_tablet_lossless.mkv`, `goodnight_phone_lossless.mkv`: מאסטר ללא אובדן איכות (כל 150 הפריימים בדיוק), לעריכה.
- `goodnight_still.png`: פריים מהאמצע (פריים 85).

לחילוץ הפריימים מהמאסטר: `ffmpeg -i goodnight_tablet_lossless.mkv f%04d.png`.
להפקה מחדש מהקוד: ראו "סרטון לילה טוב" ב-`tools/screenshot/README.md`.
