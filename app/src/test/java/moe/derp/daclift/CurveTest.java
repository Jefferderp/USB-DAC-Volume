package moe.derp.daclift;
import org.junit.Test;
import static org.junit.Assert.*;
public class CurveTest {
    @Test public void customStartAndBounds() {
        assertEquals(0,Curve.mb(67,100,9,67));
        assertEquals(173,Curve.mb(11,15,9,67));
        assertEquals(0,Curve.mb(15,15,9,100));
        assertEquals(0,Curve.mb(15,15,9,-1));
        assertEquals(60,Curve.mb(8,15,9,50));
        for (int start=0; start<=99; start++) for (int max:new int[]{1,15,30,100,250,1000}) {
            int first=Curve.firstStep(max,start);
            assertTrue(100*(first-1)<=start*max && 100*first>start*max);
            assertEquals(0,Curve.mb(first-1,max,1,start));
            assertTrue(Curve.mb(first,max,1,start)>0);
            assertEquals(900,Curve.mb(max,max,9,start));
        }
    }
    @Test public void startsAtHalf() {
        for (int max = 1; max <= 1000; ++max) {
            int last = 0;
            for (int v = 0; v <= max; ++v) {
                int gain = Curve.mb(v, max, 6);
                if (v * 2 <= max) assertEquals(0, gain);
                else assertTrue(gain > 0 && gain >= last);
                last = gain;
            }
            assertEquals(600, last);
        }
        assertEquals(280, Curve.mb(11,15,6));
        assertEquals(400, Curve.mb(25,30,6));
        assertEquals(0, Curve.mb(1,0,6));
        assertEquals(0, Curve.mb(16,15,6));
        assertEquals(1200, Curve.mb(15,15,12));
    }
}
