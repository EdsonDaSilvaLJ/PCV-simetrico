package pcv;

import java.util.BitSet;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static pcv.Fixtures.*;

class OneTreeTest {
    final Instance g = example();
    final BitSet empty = new BitSet();

    @Test void root() {
        OneTree t = OneTree.minimum(g, empty, empty);
        BitSet actual = new BitSet();
        for (Edge e : t.edges) actual.set(e.id());
        assertEquals(ids(g,"2-5","4-5","3-4","1-3","1-4"), actual);
        assertEquals(14, t.cost);
        assertEquals(3, t.degree[4]);
        assertEquals(1, t.degree[2]);
    }

    @Test void restrictedTrees() {
        assertEquals(15, OneTree.minimum(g, empty, ids(g,"3-4")).cost);
        BitSet forced = ids(g,"1-2");
        OneTree t = OneTree.minimum(g, forced, empty);
        assertTrue(java.util.Arrays.stream(t.edges).anyMatch(e -> forced.get(e.id())));
        assertEquals(20, t.cost);
    }

    @Test void infeasible() {
        assertNull(OneTree.minimum(g, ids(g,"1-3","2-3","3-4"), empty));
        assertNull(OneTree.minimum(g, ids(g,"2-3","3-4","2-4"), empty));
        assertNull(OneTree.minimum(g, empty, ids(g,"1-2","2-3","2-4","2-5")));
        assertNull(OneTree.minimum(g, empty, ids(g,"1-2","1-3","1-4")));
    }
}
