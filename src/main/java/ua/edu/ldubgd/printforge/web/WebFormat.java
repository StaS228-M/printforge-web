package ua.edu.ldubgd.printforge.web;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

@Component("webFormat")
public class WebFormat {
    private static final Locale UKRAINIAN = Locale.forLanguageTag("uk-UA");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMM, HH:mm", UKRAINIAN)
            .withZone(ZoneId.of("Europe/Kyiv"));

    public String date(Instant instant) {
        return instant == null ? "" : DATE.format(instant);
    }

    public String money(BigDecimal amount) {
        NumberFormat format = NumberFormat.getNumberInstance(UKRAINIAN);
        format.setMinimumFractionDigits(2);
        format.setMaximumFractionDigits(2);
        return format.format(amount) + " ₴";
    }

    public String orderPrice(BigDecimal amount) {
        return amount == null ? "Ціна після уточнення" : money(amount);
    }

    public String grams(Integer amount) {
        return amount == null ? "Маса уточнюється" : NumberFormat.getIntegerInstance(UKRAINIAN).format(amount) + " г";
    }
}
