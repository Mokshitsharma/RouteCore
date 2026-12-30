package routecore.bench;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RealRoutesTest {

    /** Published example: 81 of 263 gives 25.5% to 36.6% (Newcombe 1998, score method). */
    @Test
    void wilsonIntervalMatchesThePublishedExample() {
        double[] w = RealRoutes.wilson(81, 263);
        assertEquals(0.2553, w[0], 5e-4);
        assertEquals(0.3662, w[1], 5e-4);
    }
}
