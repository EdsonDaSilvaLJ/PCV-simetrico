package pcv;

import java.io.IOException;
import java.util.PriorityQueue;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SearchQueueTest {
    @Test void mergesDiskRunsInBoundAndCreationOrder() throws IOException {
        Edge[] edges = Instance.example().edges;
        Random random = new Random(1);
        PriorityQueue<Pending> reference = new PriorityQueue<>();
        // Um orçamento pequeno força mais de 64 blocos, inclusive intercalações.
        try (var queue = new SearchQueue(edges, 300)) {
            for (int id = 0; id < 500; id++) {
                Edge next = id % 5 == 0 ? null : edges[id % edges.length];
                Pending node = new Pending(id, random.nextInt(10), new short[]{-1, 2, (short)id}, next);
                queue.add(node);
                reference.add(node);
                if (id % 4 == 0) checkNext(reference, queue);
            }
            while (!reference.isEmpty()) checkNext(reference, queue);
            assertEquals(0, queue.size());
        }
    }

    private void checkNext(PriorityQueue<Pending> reference, SearchQueue queue) throws IOException {
        Pending expected = reference.remove();
        assertEquals(expected.id(), queue.element().id());
        Pending actual = queue.remove();
        assertEquals(expected.id(), actual.id());
        assertEquals(expected.bound(), actual.bound());
        assertEquals(expected.nextEdge(), actual.nextEdge());
        assertArrayEquals(expected.path(), actual.path());
        assertEquals(reference.size(), queue.size());
    }
}
