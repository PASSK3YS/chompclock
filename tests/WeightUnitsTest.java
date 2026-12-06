package net.colfer.chompclock;
class WeightUnitsTest {
    public static void main(String[] args) {
        check(Math.abs(WeightUnits.kgToPounds(WeightUnits.stoneToKg(11,4))-158) < 0.000001);
        check(WeightUnits.stoneDisplayTenthsOfPound(WeightUnits.poundsToKg(153.96)) == 1540);
        boolean rejected = false;
        try { WeightUnits.stoneToKg(10,14); } catch(IllegalArgumentException e) { rejected = true; }
        check(rejected);
    }
    private static void check(boolean ok) { if(!ok) throw new AssertionError("Weight conversion"); }
}
