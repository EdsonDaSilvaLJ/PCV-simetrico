package pcv;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static pcv.Fixtures.*;

class ExamplesTest {
    private void check(Instance g, long lb, String branch, long optimum, int... route) {
        BitSet empty = new BitSet();
        OneTree root = OneTree.minimum(g, empty, empty);
        assertEquals(lb, root.cost);
        assertEquals(3, root.degree[4]);
        Edge first = BranchAndBound.chooseEdge(new Node(0,0,empty,empty,root));
        assertEquals(branch, first.u()+"-"+first.v());
        Result r = new BranchAndBound().solve(g);
        assertEquals(optimum, r.bestCost);
        assertArrayEquals(route, r.tour);
    }
    @Test void slides() { check(example(),14,"3-4",16,1,3,5,2,4,1); }
    @Test void classroom() { check(exercise(),15,"2-4",18,1,4,3,2,5,1); }
}
