package pcv;

import java.util.*;

final class Fixtures {
    static Instance example() { return Instance.example(); }
    static Instance exercise() { return Instance.exercise(); }
    static BitSet ids(Instance g, String... pairs) {
        BitSet result = new BitSet();
        for (String pair : pairs) result.set(Arrays.stream(g.edges)
            .filter(e -> pair.equals(e.u()+"-"+e.v())).findFirst().orElseThrow().id());
        return result;
    }
}
