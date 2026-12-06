package net.colfer.chompclock;

public final class FastMath {
    private FastMath() {}
    public static long duration(String hours, String minutes) {
        try {
            int h = Integer.parseInt(hours.trim().isEmpty() ? "0" : hours);
            int m = Integer.parseInt(minutes.trim().isEmpty() ? "0" : minutes);
            return h < 0 || h > 168 || m < 0 || m > 59 || (h == 168 && m != 0)
                ? 0 : (h * 60L + m) * 60_000L;
        } catch (NumberFormatException ex) { return 0; }
    }
    public static long remaining(long end, long now) { return Math.max(0L, end - now); }
    public static float progress(long start, long end, long now) {
        return end <= start ? 0f : Math.max(0f, Math.min(1f, (float)(now-start)/(end-start)));
    }
}
