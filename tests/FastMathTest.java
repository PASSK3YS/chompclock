package net.colfer.chompclock;
public class FastMathTest {
    public static void main(String[] args) {
        check(FastMath.duration("16","30")==59400000,"custom duration");
        check(FastMath.duration("","1")==60000,"minutes only");
        check(FastMath.duration("0","60")==0,"invalid minutes");
        check(FastMath.duration("168","1")==0,"over limit");
        check(FastMath.duration("a","0")==0,"invalid text");
        check(FastMath.remaining(65000,10000)==55000,"restored end timestamp");
        check(FastMath.remaining(65000,66000)==0,"past target");
        check(FastMath.progress(0,100,25)==0.25f,"progress");
        check(FastMath.progress(0,100,105)==1f,"cap");
    }
    private static void check(boolean ok, String msg) { if(!ok) throw new AssertionError(msg); }
}
