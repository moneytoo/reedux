package app.reedux;

import android.content.Context;
import android.icu.text.DisplayContext;
import android.icu.text.RelativeDateTimeFormatter;
import android.icu.util.ULocale;

import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

final class Format {
    private static final long[] SIZES = {31536000, 2592000, 604800, 86400, 3600, 60};
    private static final RelativeDateTimeFormatter.RelativeDateTimeUnit[] UNITS = {
            RelativeDateTimeFormatter.RelativeDateTimeUnit.YEAR,
            RelativeDateTimeFormatter.RelativeDateTimeUnit.MONTH,
            RelativeDateTimeFormatter.RelativeDateTimeUnit.WEEK,
            RelativeDateTimeFormatter.RelativeDateTimeUnit.DAY,
            RelativeDateTimeFormatter.RelativeDateTimeUnit.HOUR,
            RelativeDateTimeFormatter.RelativeDateTimeUnit.MINUTE,
    };
    private static RelativeDateTimeFormatter relative;
    private static SimpleDateFormat full;
    private static NumberFormat number;

    private Format() {
    }

    static void init(Context c) {
        Locale locale = Locale.getDefault();
        relative = RelativeDateTimeFormatter.getInstance(ULocale.forLocale(locale), null,
                RelativeDateTimeFormatter.Style.NARROW, DisplayContext.CAPITALIZATION_NONE);
        boolean h24 = android.text.format.DateFormat.is24HourFormat(c);
        String pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, h24 ? "yMMMMdHHmm" : "yMMMMdhmma");
        full = new SimpleDateFormat(pattern, locale);
        number = NumberFormat.getInstance(locale);
    }

    static String relativeTime(long ms, long now) {
        long sec = Math.max(0, (now - ms) / 1000);
        for (int i = 0; i < SIZES.length; i++) {
            if (sec >= SIZES[i]) return relative.formatNumeric(-(double) (sec / SIZES[i]), UNITS[i]);
        }
        return relative.format(0, RelativeDateTimeFormatter.RelativeDateTimeUnit.SECOND);
    }

    static String longDate(long ms) {
        return full.format(new Date(ms));
    }

    static String count(int n) {
        return n > 0 ? number.format(n) : "";
    }

    static String articles(int n) {
        return n > 0 ? number.format(n) + (n == 1 ? " article" : " articles") : "";
    }
}
