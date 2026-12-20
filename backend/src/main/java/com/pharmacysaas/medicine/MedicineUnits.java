package com.pharmacysaas.medicine;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class MedicineUnits {
    private static final Pattern TABLET_COUNT = Pattern.compile(
            "(\\d+)\\s*(?:tablets?|tabs?)", Pattern.CASE_INSENSITIVE);
    private static final Pattern NUMBER = Pattern.compile("\\d+");
    private static final int MAX_UNITS_PER_PACK = 100_000;

    private MedicineUnits() {}

    public static int unitsPerPack(String dosageForm, String packSize) {
        if (dosageForm == null || !dosageForm.toLowerCase(java.util.Locale.ROOT).contains("tablet")) {
            return 1;
        }
        if (packSize == null || packSize.isBlank()) return 1;

        Matcher tabletCount = TABLET_COUNT.matcher(packSize);
        String count = null;
        if (tabletCount.find()) {
            count = tabletCount.group(1);
        } else {
            Matcher numbers = NUMBER.matcher(packSize);
            while (numbers.find()) count = numbers.group();
        }
        if (count == null) return 1;

        try {
            int units = Integer.parseInt(count);
            if (units < 1 || units > MAX_UNITS_PER_PACK) {
                throw new IllegalArgumentException("Tablet count per strip must be between 1 and "
                        + MAX_UNITS_PER_PACK);
            }
            return units;
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("Tablet count per strip is invalid", exception);
        }
    }
}
