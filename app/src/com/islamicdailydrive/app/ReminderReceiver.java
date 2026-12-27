package com.islamicdailydrive.app;
import android.app.*;
import android.content.*;
import android.os.Build;
import java.util.Calendar;

/**
 * On-device scheduled notifications (no server / no Firebase needed).
 * They work offline. True remote push (messages sent anytime by the owner)
 * would need Firebase Cloud Messaging + a server account, added later.
 *
 * Schedule:
 *   06:30 daily  - Verse of the Day reminder
 *   13:00 daily  - Hadith reminder
 *   19:00 daily  - Evening adhkar reminder
 *   11:00 Friday - Jumu'ah reminder
 * Content rotates by day-of-year through built-in authentic reminders.
 */
public class ReminderReceiver extends BroadcastReceiver {
    public static final int SLOT_VERSE = 1, SLOT_HADITH = 2, SLOT_ADHKAR = 3, SLOT_JUMUAH = 4;

    static final String[] VERSES = {
        "\"Indeed, with hardship comes ease.\" — Qur'an 94:6",
        "\"So remember Me; I will remember you.\" — Qur'an 2:152",
        "\"Verily, in the remembrance of Allah do hearts find rest.\" — Qur'an 13:28",
        "\"Call upon Me; I will respond to you.\" — Qur'an 40:60",
        "\"Whoever relies upon Allah, He is sufficient for him.\" — Qur'an 65:3",
        "\"Allah does not burden a soul beyond what it can bear.\" — Qur'an 2:286",
        "\"If you are grateful, I will surely increase you.\" — Qur'an 14:7",
        "\"Do not weaken and do not grieve, for you will be superior if you are believers.\" — Qur'an 3:139",
        "\"When My servants ask you about Me, I am near.\" — Qur'an 2:186",
        "\"Establish prayer for My remembrance.\" — Qur'an 20:14"
    };
    static final String[] HADITH = {
        "\"The best among you are those who learn the Qur'an and teach it.\" — Sahih al-Bukhari 5027",
        "\"Make things easy and do not make them difficult.\" — Sahih al-Bukhari 69",
        "\"Purity is half of faith.\" — Sahih Muslim 223",
        "\"Speak good or remain silent.\" — Sahih al-Bukhari 6018; Sahih Muslim 47",
        "\"The most beloved deeds to Allah are the most consistent, even if small.\" — Sahih al-Bukhari 6464",
        "\"Allah is Gentle and loves gentleness in all things.\" — Sahih Muslim 2593",
        "\"Your smile for your brother is charity.\" — Jami' at-Tirmidhi 1956",
        "\"Whoever guides someone to goodness will have a reward like the one who did it.\" — Sahih Muslim 1893",
        "\"The upper hand is better than the lower hand.\" — Sahih al-Bukhari 1429",
        "\"None of you truly believes until he loves for his brother what he loves for himself.\" — Sahih al-Bukhari 13"
    };
    static final String[] ADHKAR = {
        "Evening adhkar time: say SubhanAllahi wa bihamdihi 100 times. — Sahih al-Bukhari 6405",
        "Before sleep, recite Ayat al-Kursi (Qur'an 2:255) for Allah's protection. — Sahih al-Bukhari 2311",
        "Sayyidul Istighfar: the master dua for forgiveness. Open the app and recite it. — Sahih al-Bukhari 6306",
        "Bedtime dhikr taught to Fatimah: SubhanAllah 33, Alhamdulillah 33, Allahu Akbar 34. — Sahih al-Bukhari 3113",
        "Complete your evening adhkar with audio in the app before Maghrib passes.",
        "End your day with Astaghfirullah and gratitude for today's blessings."
    };
    static final String[] JUMUAH = {
        "Jumu'ah Mubarak! There is an hour today when dua is not turned away. — Sahih al-Bukhari 935; Sahih Muslim 852",
        "Jumu'ah Mubarak! Send blessings upon the Prophet today. — Abu Dawud 1047",
        "Jumu'ah Mubarak! Read Surah Al-Kahf today. — Sahih Muslim 809"
    };

    public void onReceive(Context c, Intent i) {
        int slot = i.getIntExtra("slot", SLOT_VERSE);
        int day = Calendar.getInstance().get(Calendar.DAY_OF_YEAR);
        String title, text;
        switch (slot) {
            case SLOT_HADITH: title = "Hadith Reminder"; text = HADITH[day % HADITH.length]; break;
            case SLOT_ADHKAR: title = "Evening Adhkar"; text = ADHKAR[day % ADHKAR.length]; break;
            case SLOT_JUMUAH: title = "Jumu'ah Reminder"; text = JUMUAH[(day / 7) % JUMUAH.length]; break;
            default: title = "Verse of the Day"; text = VERSES[day % VERSES.length];
        }
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26)
            nm.createNotificationChannel(new NotificationChannel("daily", "Daily Reminders", NotificationManager.IMPORTANCE_DEFAULT));
        Intent open = new Intent(c, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, slot, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(c, "daily") : new Notification.Builder(c);
        b.setSmallIcon(android.R.drawable.ic_dialog_info)
         .setContentTitle(title)
         .setContentText(text)
         .setStyle(new Notification.BigTextStyle().bigText(text))
         .setContentIntent(pi).setAutoCancel(true);
        nm.notify(slot, b.build());
        scheduleAll(c); // queue the next occurrences
    }

    public static void scheduleAll(Context c) {
        scheduleDaily(c, SLOT_VERSE, 6, 30);
        scheduleDaily(c, SLOT_HADITH, 13, 0);
        scheduleDaily(c, SLOT_ADHKAR, 19, 0);
        scheduleFriday(c);
    }
    // Backwards-compatible name used by older code paths.
    public static void schedule(Context c) { scheduleAll(c); }

    private static void scheduleDaily(Context c, int slot, int hour, int minute) {
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, hour); cal.set(Calendar.MINUTE, minute); cal.set(Calendar.SECOND, 0);
        if (cal.getTimeInMillis() <= System.currentTimeMillis()) cal.add(Calendar.DAY_OF_YEAR, 1);
        setAlarm(c, slot, cal.getTimeInMillis());
    }
    private static void scheduleFriday(Context c) {
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, 11); cal.set(Calendar.MINUTE, 0); cal.set(Calendar.SECOND, 0);
        while (cal.get(Calendar.DAY_OF_WEEK) != Calendar.FRIDAY
                || cal.getTimeInMillis() <= System.currentTimeMillis())
            cal.add(Calendar.DAY_OF_YEAR, 1);
        setAlarm(c, SLOT_JUMUAH, cal.getTimeInMillis());
    }
    private static void setAlarm(Context c, int slot, long when) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        Intent i = new Intent(c, ReminderReceiver.class); i.putExtra("slot", slot);
        PendingIntent pi = PendingIntent.getBroadcast(c, slot, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        try {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms())
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, pi);
            else
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, pi);
        } catch (Exception e) {
            am.set(AlarmManager.RTC_WAKEUP, when, pi);
        }
    }
}
