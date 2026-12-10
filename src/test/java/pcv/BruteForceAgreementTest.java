package pcv;

import java.util.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

class BruteForceAgreementTest {
    @ParameterizedTest @ValueSource(ints={4,5,6,7,8,9})
    void compare(int n) {
        for (int seed = 1; seed <= 50; seed++) {
            Instance g = Instance.generate(n, seed).graph();
            long optimum = Benchmark.bruteForce(g);
            Result r = new BranchAndBound().solve(g);
            assertEquals(optimum, r.bestCost, "n="+n+" seed="+seed);
            assertTrue(r.rootLb <= optimum);
        }
    }

    @ParameterizedTest @ValueSource(ints={4,5,6})
    void monotonicity(int n) {
        for (int seed = 1; seed <= 10; seed++) {
            Instance g = Instance.generate(n, seed).graph();
            BitSet empty = new BitSet();
            checkChildren(g, new Node(0,0,empty,empty,OneTree.minimum(g,empty,empty)));
        }
    }
    private void checkChildren(Instance g, Node p) {
        Edge edge = BranchAndBound.chooseEdge(p);
        if (edge == null) return;
        for (boolean force : new boolean[]{false,true}) {
            BitSet i = (BitSet)p.included().clone(), e = (BitSet)p.excluded().clone();
            (force ? i : e).set(edge.id());
            OneTree child = OneTree.minimum(g,i,e);
            if (child != null) {
                assertTrue(child.cost >= p.tree().cost);
                checkChildren(g, new Node(0,p.depth()+1,i,e,child));
            }
        }
    }
}
