package net.colfer.chompclock;

public final class WeightUnits {
    public static final double KG_PER_LB = 0.45359237;
    private WeightUnits() {}
    public static double poundsToKg(double pounds) { return pounds * KG_PER_LB; }
    public static double kgToPounds(double kg) { return kg / KG_PER_LB; }
    public static double stoneToKg(int stone, double pounds) {
        if (stone < 0 || !Double.isFinite(pounds) || pounds < 0 || pounds >= 14)
            throw new IllegalArgumentException("Use nonnegative stone and 0 to less than 14 pounds");
        return poundsToKg(stone*14.0 + pounds);
    }
    // Round before splitting so 13.96 lb carries to the next stone.
    public static long stoneDisplayTenthsOfPound(double kg) { return Math.round(kgToPounds(kg)*10); }
}
