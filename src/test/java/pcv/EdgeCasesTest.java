package pcv;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EdgeCasesTest {
    @Test void twoCities() {
        Result r = new BranchAndBound().solve(new Instance(new int[][]{{0,7},{7,0}}));
        assertEquals(14, r.bestCost);
        assertEquals(0, r.explored);
        assertArrayEquals(new int[]{1,2,1}, r.tour);
    }
    @Test void triangle() {
        Result r = new BranchAndBound().solve(new Instance(new int[][]{{0,3,4},{3,0,5},{4,5,0}}));
        assertEquals(12, r.bestCost);
        assertArrayEquals(new int[]{1,2,3,1}, r.tour);
    }
    @Test void tiesAndCollinearPoints() {
        int n = 6;
        int[][] equal = new int[n][n], line = new int[n][n];
        for (int i=0; i<n; i++) for (int j=0; j<n; j++) {
            equal[i][j] = i == j ? 0 : 7;
            line[i][j] = Math.abs(i-j);
        }
        assertEquals(42, new BranchAndBound().solve(new Instance(equal)).bestCost);
        assertEquals(10, new BranchAndBound().solve(new Instance(line)).bestCost);
    }
}
