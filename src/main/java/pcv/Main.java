package pcv;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.*;

public final class Main {
    static final Path DADOS = Path.of("resultados");
    public static void main(String[] args) throws Exception {
        Files.createDirectories(DADOS);
        try (var canal = java.nio.channels.FileChannel.open(DADOS.resolve(".lock"),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE); var lock = canal.tryLock()) {
            if (lock == null) throw new IOException("Já existe uma execução ou configuração em andamento.");
            if (args.length > 0 && args[0].equals("configurar")) Experimento.configurar(args);
            else if (args.length == 1 && args[0].equals("iniciar")) Experimento.iniciar();
            else throw new IllegalArgumentException("Use configurar ou iniciar.");
        }
    }
}

// 2. Busca pelo menor limite: seleção, ramificação e poda
final class BranchAndBound {
    Result solve(Instance g) { return solve(g, 0); }

    Result solve(Instance g, int segundos) {
        Result r = new Result();
        if (g.n <= 2) return r.trivial(g);
        // Na raiz nenhuma estrada é obrigatória ou proibida. A 1-árvore dá o primeiro limite inferior.
        BitSet empty = new BitSet();
        OneTree root = OneTree.minimum(g, empty, empty);
        r.rootLb = root.cost;
        long budget = Math.min(128L << 20, Runtime.getRuntime().maxMemory() / 5);
        BitSet included = new BitSet();
        BitSet excluded = new BitSet();
        r.maxQueue = 1;
        r.sampleHeap();
        try (SearchQueue queue = new SearchQueue(g.edges, budget)) {
            queue.add(new Pending(r.created++, root.cost, new short[0], chooseEdge(root, empty)));
            while (queue.size() > 0) {
                r.finalGlobalLb=queue.element().bound();
                if (r.expirou(segundos)) { r.status="TIMEOUT"; break; }
                Pending p = queue.remove();
                // A fila devolve o menor limite. Se ele já alcançou a melhor rota, podemos encerrar toda a fila.
                if (p.bound() >= r.bestCost) {
                    r.prunedBound++;
                    r.prunedAtEnd = queue.size();
                    break;
                }
                r.explored++;
                // Reconstrói as restrições em dois vetores reutilizados por toda a busca.
                included.clear();
                excluded.clear();
                for (short step : p.path()) {
                    BitSet target = step > 0 ? included : excluded;
                    target.set(Math.abs(step) - 1);
                }
                Edge decision = p.nextEdge();
                // Uma 1-árvore conexa com grau dois em todas as cidades já forma uma rota.
                if (decision == null) {
                    r.tour = checkedTour(g, OneTree.minimum(g, included, excluded));
                    r.bestCost = p.bound();
                    r.tours++;
                    r.firstMs=r.elapsed();
                    continue;
                }
                for (int side = 0; side < 2; side++) {
                    boolean required = side == 1;
                    BitSet changed = required ? included : excluded;
                    changed.set(decision.id());
                    long id = r.created++;
                    int depth = p.path().length + 1;
                    r.maxDepth = Math.max(r.maxDepth, depth);
                    // Cada filho recebe seu próprio limite. Só entram na fila os ramos viáveis que podem melhorar a rota.
                    OneTree child = OneTree.minimum(g, included, excluded);
                    if (child == null) r.infeasible++;
                    else if (child.cost >= r.bestCost) r.prunedBound++;
                    else {
                        short[] path = Arrays.copyOf(p.path(), depth);
                        path[depth-1] = (short) ((decision.id()+1) * (required ? 1 : -1));
                        queue.add(new Pending(id, child.cost, path, chooseEdge(child, included)));
                    }
                    changed.clear(decision.id());
                }
                r.maxQueue = Math.max(r.maxQueue, queue.size());
                if (r.explored % 1000 == 0) {
                    r.sampleHeap();
                }
            }
        } catch (IOException error) {
            r.status = "ERRO";
            System.err.println("Falha no arquivo temporário da fila: " + error);
        } catch (OutOfMemoryError error) {
            // O pai em expansão ainda cobre qualquer filho que faltou inserir.
            r.status="OOM";
        }
        if (r.status==null) { r.status="OPT"; r.finalGlobalLb=r.bestCost; }
        r.timeMs=r.elapsed();
        r.sampleHeap();
        return r;
    }

    static int[] checkedTour(Instance g, OneTree tree) {
        int[][] adjacent = new int[g.n+1][2];
        int[] count = new int[g.n+1];
        for (Edge e : tree.edges) {
            adjacent[e.u()][count[e.u()]++] = e.v();
            adjacent[e.v()][count[e.v()]++] = e.u();
        }
        boolean[] seen = new boolean[g.n+1];
        int[] route = new int[g.n+1];
        route[0] = 1;
        long cost = 0;
        for (int k = 0; k < g.n; k++) {
            int u = route[k];
            if (seen[u] || count[u] != 2) throw new IllegalStateException("Ciclo inválido");
            seen[u] = true;
            int a = adjacent[u][0], b = adjacent[u][1];
            int next = k == 0 ? Math.min(a,b) : (a == route[k-1] ? b : a);
            route[k+1] = next;
            cost += g.cost(u,next);
        }
        if (route[g.n] != 1 || cost != tree.cost) throw new IllegalStateException("Rota inválida");
        return route;
    }

    /** Retorna null se todos os vértices têm grau dois. */
    static Edge chooseEdge(Node node) {
        return chooseEdge(node.tree(), node.included());
    }

    static Edge chooseEdge(OneTree t, BitSet included) {
        for (int i = 1; i < t.degree.length; i++) {
            if (t.degree[i] <= 2) continue;
            Edge best = null;
            for (Edge e : t.edges) {
                if (!e.touches(i) || included.get(e.id())) continue;
                if (best == null || e.cost() > best.cost() ||
                    (e.cost() == best.cost() && e.other(i) < best.other(i))) best = e;
            }
            if (best == null) throw new IllegalStateException("Nenhuma aresta livre");
            return best;
        }
        return null;
    }
}

// 3. Relaxação do PCV: construção da 1-árvore
final class OneTree {
    final Edge[] edges;
    final int[] degree;
    long cost;
    private int count;

    OneTree(int n) {
        edges = new Edge[n];
        degree = new int[n+1];
    }

    void add(Edge e) {
        edges[count++] = e;
        degree[e.u()]++;
        degree[e.v()]++;
        cost += e.cost();
    }

    /** null indica inviabilidade de acordo com as regras mínimas do modo fiel. */
    static OneTree minimum(Instance g, BitSet included, BitSet excluded) {
        if (included.intersects(excluded)) return null;
        OneTree tree = new OneTree(g.n);
        UnionFind forest = new UnionFind(g.n);
        // 1. Aceite primeiro as arestas obrigatórias. Um ciclo interno ou três obrigatórias na mesma cidade inviabilizam o ramo.
        for (int id = included.nextSetBit(0); id >= 0; id = included.nextSetBit(id+1)) {
            Edge e = g.edges[id];
            if (tree.degree[e.u()] == 2 || tree.degree[e.v()] == 2) return null;
            if (e.u() != 1 && !forest.join(e.u(), e.v())) return null;
            tree.add(e);
        }
        // 2. Kruskal conecta as cidades de 2 a n com n−2 arestas internas, evitando ciclos.
        for (Edge e : g.interior) {
            if (tree.count - tree.degree[1] == g.n - 2) break;
            if (!excluded.get(e.id()) && forest.join(e.u(), e.v())) tree.add(e);
        }
        if (tree.count - tree.degree[1] != g.n - 2) return null;
        // 3. Complete as duas ligações da origem. Toda rota é uma 1-árvore, portanto este custo é um limite inferior.
        for (Edge e : g.root) {
            if (tree.degree[1] == 2) break;
            if (!included.get(e.id()) && !excluded.get(e.id())) tree.add(e);
        }
        return tree.degree[1] == 2 ? tree : null;
    }
}

// 4. Kruskal: controle dos componentes conexos
final class UnionFind {
    private final int[] parent, size;
    UnionFind(int n) {
        parent = new int[n+1];
        size = new int[n+1];
        for (int i = 1; i <= n; i++) { parent[i] = i; size[i] = 1; }
    }
    private int find(int i) {
        while (i != parent[i]) {
            parent[i] = parent[parent[i]];
            i = parent[i];
        }
        return i;
    }
    boolean join(int u, int v) {
        int a = find(u), b = find(v);
        if (a == b) return false;
        if (size[a] < size[b]) { int tmp = a; a = b; b = tmp; }
        parent[b] = a;
        size[a] += size[b];
        return true;
    }
}

// 5. Estradas e subproblemas na fila
record Edge(int u, int v, int cost, int id) {
    public boolean touches(int i) { return u == i || v == i; }
    public int other(int i) {
        if (i == u) return v;
        if (i == v) return u;
        throw new IllegalArgumentException("Vértice fora da aresta");
    }
}

record Node(long id, int depth, BitSet included, BitSet excluded, OneTree tree) {}

// Para até 200 cidades há no máximo 19.900 arestas. O sinal distingue
// inclusão de exclusão e somamos 1 para codificar também a aresta zero.
record Pending(long id, long bound, short[] path, Edge nextEdge) implements Comparable<Pending> {
    public int compareTo(Pending other) {
        int byBound = Long.compare(bound, other.bound);
        return byBound == 0 ? Long.compare(id, other.id) : byBound;
    }

    long estimatedBytes() {
        return 96L + 2L * path.length;
    }

    void write(DataOutputStream out) throws IOException {
        out.writeLong(id);
        out.writeLong(bound);
        out.writeShort(nextEdge == null ? -1 : nextEdge.id());
        out.writeShort(path.length);
        for (short step : path) out.writeShort(step);
    }

    static Pending read(DataInputStream in, Edge[] edges) throws IOException {
        long id = in.readLong();
        long bound = in.readLong();
        int next = in.readShort();
        short[] path = new short[in.readUnsignedShort()];
        for (int i = 0; i < path.length; i++) path[i] = in.readShort();
        return new Pending(id, bound, path, next < 0 ? null : edges[next]);
    }
}

// Cada arquivo é uma fila ordenada. Para selecionar o mínimo global basta
// comparar as cabeças desses arquivos com a cabeça da fila em memória.
final class SearchQueue implements AutoCloseable {
    private final PriorityQueue<Pending> memory = new PriorityQueue<>();
    private final PriorityQueue<Run> runs = new PriorityQueue<>(Comparator.comparing(run -> run.head));
    private final Edge[] edges;
    private final long budget;
    private long bytes, size;

    SearchQueue(Edge[] edges, long budget) {
        if (edges.length > Short.MAX_VALUE) throw new IllegalArgumentException("Grafo grande demais");
        this.edges = edges;
        this.budget = budget;
    }

    long size() { return size; }

    void add(Pending node) throws IOException {
        memory.add(node);
        bytes += node.estimatedBytes();
        size++;
        if (bytes >= budget) spill();
    }

    Pending element() {
        if (runs.isEmpty()) return memory.element();
        Pending disk = runs.element().head;
        return memory.isEmpty() || disk.compareTo(memory.element()) < 0 ? disk : memory.element();
    }

    Pending remove() throws IOException {
        Pending first = element();
        if (first == memory.peek()) {
            memory.remove();
            bytes -= first.estimatedBytes();
        } else {
            Run run = runs.remove();
            try {
                run.advance();
                if (run.head == null) run.close();
                else runs.add(run);
            } catch (IOException error) {
                run.close();
                throw error;
            }
        }
        size--;
        return first;
    }

    private void spill() throws IOException {
        // Limita também os descritores e buffers de leitura dos arquivos.
        if (runs.size() >= 64) {
            Run a = smallest();
            try (a; Run b = smallest()) {
                writeRun(a.remaining + b.remaining, out -> {
                    while (a.head != null || b.head != null) {
                        Run next = b.head == null || (a.head != null && a.head.compareTo(b.head) < 0) ? a : b;
                        next.head.write(out);
                        next.advance();
                    }
                });
            }
        }
        writeRun(memory.size(), out -> {
            while (!memory.isEmpty()) memory.remove().write(out);
        });
        bytes = 0;
    }

    private Run smallest() {
        Run run = Collections.min(runs, Comparator.comparingLong(r -> r.remaining));
        runs.remove(run);
        return run;
    }

    private interface Writer {
        void write(DataOutputStream out) throws IOException;
    }

    private void writeRun(long count, Writer writer) throws IOException {
        Path file = Files.createTempFile("pcv-fila-", ".bin");
        try {
            try (var out = new DataOutputStream(new QueueOutput(file))) {
                writer.write(out);
            }
            runs.add(new Run(file, count));
        } finally {
            Files.deleteIfExists(file);
        }
    }

    // Reserva espaço para o CSV e para o sistema mesmo em buscas muito grandes.
    private static final class QueueOutput extends BufferedOutputStream {
        private final Path file;
        private long nextCheck;

        QueueOutput(Path file) throws IOException {
            super(Files.newOutputStream(file), 65536);
            this.file = file;
        }

        @Override public synchronized void write(byte[] data, int off, int len) throws IOException {
            if (nextCheck <= 0) {
                if (Files.getFileStore(file).getUsableSpace() < (512L << 20))
                    throw new IOException("Menos de 512 MiB livres para a fila em " + file.getParent());
                nextCheck = 16L << 20;
            }
            super.write(data, off, len);
            nextCheck -= len;
        }
    }

    private final class Run implements AutoCloseable {
        final DataInputStream input;
        long remaining;
        Pending head;

        Run(Path file, long count) throws IOException {
            input = new DataInputStream(new BufferedInputStream(Files.newInputStream(file, StandardOpenOption.DELETE_ON_CLOSE)));
            remaining = count;
            try {
                head = Pending.read(input, edges);
            } catch (IOException e) {
                close();
                throw e;
            }
        }

        void advance() throws IOException {
            remaining--;
            head = remaining == 0 ? null : Pending.read(input, edges);
        }

        public void close() throws IOException { input.close(); }
    }

    public void close() throws IOException {
        memory.clear();
        IOException failure = null;
        while (!runs.isEmpty()) {
            try { runs.remove().close(); }
            catch (IOException e) { failure = e; }
        }
        if (failure != null) throw failure;
    }
}

// 6. Entrada de dados: matriz, exemplos e geração por semente
/** A API numera as cidades de 1 a n; a matriz de entrada é zero-based. */
final class Instance {
    public final int n;
    private final int[][] costs;
    final Edge[] edges, interior, root;

    public Instance(int[][] matrix) {
        n = matrix.length;

        costs = new int[n][];
        for (int i = 0; i < n; i++) {
            if (matrix[i].length != n) throw new IllegalArgumentException("Matriz não quadrada");
            costs[i] = matrix[i].clone();
        }
        List<Edge> all = new ArrayList<>();
        for (int u = 1; u <= n; u++) {
            for (int v = u + 1; v <= n; v++) {
                if (cost(u,v) != cost(v,u)) throw new IllegalArgumentException("Matriz assimétrica");
                all.add(new Edge(u, v, cost(u,v), all.size()));
            }
        }
        edges = all.toArray(Edge[]::new);
        all.sort(Comparator.comparingInt(Edge::cost).thenComparingInt(Edge::id));
        interior = all.stream().filter(e -> e.u() != 1).toArray(Edge[]::new);
        root = all.stream().filter(e -> e.u() == 1).toArray(Edge[]::new);
    }

    public int cost(int u, int v) { return costs[u-1][v-1]; }

    static Instance example() {
        return new Instance(new int[][]{{0,10,2,4,6},{10,0,9,3,1},{2,9,0,5,6},{4,3,5,0,2},{6,1,6,2,0}});
    }
    static Instance exercise() {
        return new Instance(new int[][]{{0,11,10,3,2},{11,0,8,5,3},{10,8,0,2,9},{3,5,2,0,12},{2,3,9,12,0}});
    }

    record Sample(Instance graph, double[][] points) {}
    static Sample generate(int n, long seed) {
        Random random = new Random(seed);
        double[][] points = new double[n][2];
        int[][] costs = new int[n][n];
        for (int i = 0; i < n; i++) {
            points[i][0] = random.nextDouble() * 1000;
            points[i][1] = random.nextDouble() * 1000;
            for (int j = 0; j < i; j++) {
                costs[i][j] = costs[j][i] = (int)Math.round(Math.hypot(
                    points[i][0]-points[j][0], points[i][1]-points[j][1]));
            }
        }
        return new Sample(new Instance(costs), points);
    }

}

// 7. Resultado de uma execução e controle do tempo
final class Result {
    final long started = System.nanoTime();
    double elapsed() { return (System.nanoTime()-started)/1e6; }
    double timeMs, firstMs, peakMb;
    boolean expirou(int segundos) {
        return segundos > 0 && System.nanoTime()-started >= TimeUnit.SECONDS.toNanos(segundos);
    }

    Result trivial(Instance g) {
        status = "TRIVIAL";
        tour = switch (g.n) {
            case 0 -> new int[0];
            case 1 -> new int[]{1};
            default -> new int[]{1,2,1};
        };
        bestCost = finalGlobalLb = g.n == 2 ? 2L*g.cost(1,2) : 0;
        firstMs = timeMs = elapsed();
        sampleHeap();
        return this;
    }

    String route() { return tour==null?"":java.util.Arrays.stream(tour).mapToObj(Integer::toString).collect(java.util.stream.Collectors.joining("-")); }
    void sampleHeap() {
        Runtime runtime=Runtime.getRuntime();
        peakMb=Math.max(peakMb,(runtime.totalMemory()-runtime.freeMemory())/1048576.0);
    }
    String status;
    int[] tour;
    long bestCost = Long.MAX_VALUE;
    long rootLb, finalGlobalLb, created, explored, prunedBound, infeasible, prunedAtEnd, tours;
    long maxQueue;
    int maxDepth;
}


// Enumeração independente das permutações, com origem fixa e uma orientação por ciclo.
final class Benchmark {
    static long bruteForce(Instance g) { return executar(g, 0).bestCost; }

    static Result executar(Instance g, int segundos) {
        Result r = new Result();
        if (g.n <= 2) return r.trivial(g);
        int[] rota = IntStream.rangeClosed(1,g.n).toArray();
        enumerar(g, rota, 1, 0, segundos, r);
        if (r.status == null) r.status = "OPT";
        r.timeMs = r.elapsed();
        r.sampleHeap();
        return r;
    }

    private static void enumerar(Instance g, int[] rota, int k, long custo, int segundos, Result r) {
        if (r.expirou(segundos)) { r.status = "TIMEOUT"; return; }
        r.explored++;
        if (k == rota.length) {
            if (rota[1] > rota[k-1]) return;
            r.tours++;
            long total = custo + g.cost(rota[k-1],1);
            if (total < r.bestCost) {
                if (r.tour == null) r.firstMs = r.elapsed();
                r.bestCost = total;
                r.tour = Arrays.copyOf(rota,k+1);
                r.tour[k] = 1;
            }
            return;
        }
        for (int i=k; i<rota.length && r.status==null; i++) {
            int cidade = rota[i];
            rota[i] = rota[k];
            rota[k] = cidade;
            enumerar(g,rota,k+1,custo+g.cost(rota[k-1],cidade),segundos,r);
            rota[k] = rota[i];
            rota[i] = cidade;
        }
    }
}

final class Experimento {
    static final Path config = Main.DADOS.resolve("configuracao.properties");
    static final Path plano = Main.DADOS.resolve("plano.csv");
    static final String BRANCH = "branch", BRUTE = "brute";
    static final String CAB = "cidades,semente,repeticao,algoritmo,timeout_segundos";
    static final Map<String,String> padroes = Map.of("sementes","5","repeticoes","2",
        "timeout-branch","0","timeout-brute","10800","forca-bruta","sim");

    static void configurar(String[] args) throws IOException {
        Properties op = new Properties();
        op.putAll(padroes);
        if (Files.exists(config)) try (var in = Files.newBufferedReader(config)) { op.load(in); }
        for (int i=1; i<args.length; i+=2) {
            String chave = args[i].replaceFirst("^--","");
            if (!args[i].startsWith("--") || !padroes.containsKey(chave) || i+1>=args.length)
                throw new IllegalArgumentException("Opção inválida: "+args[i]);
            op.setProperty(chave,args[i+1]);
        }
        int sementes = Integer.parseInt(op.getProperty("sementes"));
        int repeticoes = Integer.parseInt(op.getProperty("repeticoes"));
        int branch = Integer.parseInt(op.getProperty("timeout-branch"));
        int brute = Integer.parseInt(op.getProperty("timeout-brute"));
        String fb = op.getProperty("forca-bruta");
        if (sementes<1 || repeticoes<1 || branch<0 || brute<0 || !Set.of("sim","nao").contains(fb))
            throw new IllegalArgumentException("Verifique quantidades, timeouts e a opção sim/nao.");
        Path tmp = plano.resolveSibling("plano.tmp");
        try (var out = Files.newBufferedWriter(tmp)) {
            out.write(CAB); out.newLine();
            for (int n=0; n<=200; n += n<20 ? 1 : n<30 ? 2 : 5)
                for (int s=1; s<=sementes; s++)
                    for (int rep=1; rep<=repeticoes; rep++) {
                        String prefixo = n+","+s+","+rep+",";
                        out.write(prefixo+BRANCH+","+branch); out.newLine();
                        if (fb.equals("sim")) {
                            out.write(prefixo+BRUTE+","+brute); out.newLine();
                        }
                    }
        }
        Files.move(tmp,plano,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
        try (var out = Files.newBufferedWriter(config)) { op.store(out,"Experimento PCV"); }
        System.out.println("Plano salvo em "+plano);
    }

    static void iniciar() throws Exception {
        if (!Files.exists(plano)) configurar(new String[]{"configurar"});
        Path csv = Files.createDirectory(Main.DADOS.resolve("bateria-"+UUID.randomUUID())).resolve("execucoes.csv");
        System.out.println("Resultados: "+csv);
        try (var in = Files.newBufferedReader(plano); var out = Files.newBufferedWriter(csv)) {
            if (!CAB.equals(in.readLine())) throw new IOException("Cabeçalho inválido em "+plano);
            out.write(CAB+",status,tempo_ms,custo,rota,nos_explorados,rotas_avaliadas,primeira_rota_ms,limite_raiz,limite_final,nos_criados,podas_limite,inviaveis,podas_finais,fila_maxima,profundidade_maxima,heap_amostrado_mb");
            out.newLine(); out.flush();
            var escritor = Executors.newSingleThreadExecutor();
            Future<?> gravacao = null;
            try {
                Instance g = null;
                int ultimaSemente = -1;
                Set<String> suspensos = new HashSet<>();
                String linha;
                while ((linha=in.readLine())!=null) {
                    String[] campos = linha.split(",");
                    String algoritmo = campos[3];
                    if (suspensos.contains(algoritmo)) continue;
                    int n = Integer.parseInt(campos[0]), s = Integer.parseInt(campos[1]);
                    int segundos = Integer.parseInt(campos[4]);
                    if (g==null || g.n!=n || s!=ultimaSemente) {
                        g = Instance.generate(n,s).graph();
                        ultimaSemente = s;
                    }
                    boolean bb = algoritmo.equals(BRANCH);
                    if (!bb && !algoritmo.equals(BRUTE))
                        throw new IOException("Algoritmo desconhecido: "+algoritmo);
                    Result r;
                    long inicio = System.nanoTime();
                    try {
                        if (!bb) r = Benchmark.executar(g,segundos);
                        else if (Boolean.getBoolean("pcv.heldKarp")) {
                            linha = linha.replace(",branch,", ",branch_hk,");
                            r = new HeldKarp(g, segundos).solve();
                        } else r = new BranchAndBound().solve(g,segundos);
                    } catch (RuntimeException | OutOfMemoryError erro) {
                        r = new Result();
                        r.status = erro instanceof OutOfMemoryError ? "OOM" : "ERRO";
                        r.timeMs = (System.nanoTime()-inicio)/1e6;
                        System.err.println(algoritmo+": "+erro);
                    }
                    String registro = String.join(",",linha,r.status,""+r.timeMs,
                        r.tour==null?"":""+r.bestCost,r.route(),""+r.explored,""+r.tours,
                        r.tour==null?"":""+r.firstMs,bb && n>=3?""+r.rootLb:"",
                        bb?""+r.finalGlobalLb:"",bb?""+r.created:"",bb?""+r.prunedBound:"",
                        bb?""+r.infeasible:"",bb?""+r.prunedAtEnd:"",bb?""+r.maxQueue:"",
                        bb?""+r.maxDepth:"",""+r.peakMb);
                    if (gravacao!=null) gravacao.get();
                    gravacao = escritor.submit(() -> {
                        out.write(registro); out.newLine(); out.flush(); return null;
                    });
                    if (!Set.of("OPT","TRIVIAL").contains(r.status)) {
                        gravacao.get();
                        suspensos.add(algoritmo);
                        System.out.printf("%s suspenso nesta bateria após %s (n=%d, semente=%d).%n",
                            algoritmo,r.status,n,s);
                        if (suspensos.size()==2) break;
                    }
                }
            } finally {
                escritor.shutdown();
                if (gravacao!=null) gravacao.get();
            }
        }
    }
}

// Variante opcional: limite de Held–Karp por subgradientes, sem heurística inicial.
// Os custos são inteiros em milésimos para manter as comparações exatas.
final class HeldKarp {
    private static final long SCALE = 1000;
    private static final long INF = Long.MAX_VALUE / 4;
    private final Instance g;
    private final Edge[][] edge;
    private final Result result = new Result();
    private final int seconds;
    private final PriorityQueue<State> queue = new PriorityQueue<>(
        Comparator.comparingLong(State::bound).thenComparingLong(State::id));

    private record State(long id, long bound, BitSet forced, BitSet banned,
                         long[] prices, Edge split, int depth) {}

    HeldKarp(Instance graph, int seconds) {
        g = graph;
        this.seconds = seconds;
        edge = new Edge[g.n+1][g.n+1];
        for (Edge e : g.edges) edge[e.u()][e.v()] = edge[e.v()][e.u()] = e;
    }

    Result solve() {
        if (g.n <= 2) return result.trivial(g);
        result.sampleHeap();
        inspect(new BitSet(), new BitSet(), new long[g.n+1], 0);
        while (!queue.isEmpty() && result.status == null) {
            State node = queue.remove();
            result.finalGlobalLb = Math.min(node.bound(), result.bestCost);
            if (node.bound() >= result.bestCost) {
                result.prunedBound++;
                result.prunedAtEnd = queue.size();
                break;
            }
            result.explored++;
            BitSet banned = (BitSet)node.banned().clone();
            banned.set(node.split().id());
            inspect(node.forced(), banned, node.prices(), node.depth()+1);
            if (result.status != null) break;
            BitSet forced = (BitSet)node.forced().clone();
            forced.set(node.split().id());
            inspect(forced, node.banned(), node.prices(), node.depth()+1);
        }
        if (result.status == null) {
            if (result.tour == null) throw new IllegalStateException("Busca sem rota");
            result.status = "OPT";
            result.finalGlobalLb = result.bestCost;
        }
        result.timeMs = result.elapsed();
        result.sampleHeap();
        return result;
    }

    private void inspect(BitSet forced, BitSet banned, long[] initial, int depth) {
        long id = result.created++;
        result.maxDepth = Math.max(result.maxDepth, depth);
        int[] mandatory = new int[g.n+1];
        for (int i=forced.nextSetBit(0); i>=0; i=forced.nextSetBit(i+1)) {
            Edge e = g.edges[i];
            if (++mandatory[e.u()] > 2 || ++mandatory[e.v()] > 2) {
                result.infeasible++;
                return;
            }
        }
        long[] prices = initial.clone();
        long[] bestPrices = prices.clone();
        int[] previous = new int[g.n+1];
        long best = Long.MIN_VALUE;
        Edge split = null;
        int iterations = depth == 0 ? 600 : 90;
        for (int k=0; k<iterations; k++) {
            if (result.expirou(seconds)) {
                result.status = "TIMEOUT";
                return;
            }
            OneTree tree = minimum(prices, forced, banned, mandatory);
            if (tree == null) {
                result.infeasible++;
                return;
            }
            // Em todo ciclo os graus são 2, logo a correção total é zero.
            long bound = tree.cost * SCALE;
            int violations = 0;
            for (int v=1; v<=g.n; v++) {
                int delta = tree.degree[v]-2;
                bound += prices[v]*delta;
                violations += delta*delta;
            }
            long rounded = -Math.floorDiv(-bound, SCALE);
            if (depth == 0) result.rootLb = result.finalGlobalLb = Math.max(result.rootLb, rounded);
            if (rounded >= result.bestCost) {
                result.prunedBound++;
                return;
            }
            if (violations == 0) {
                result.tour = BranchAndBound.checkedTour(g, tree);
                result.bestCost = tree.cost;
                if (result.tours++ == 0) result.firstMs = result.elapsed();
                return;
            }
            if (bound > best) {
                best = bound;
                System.arraycopy(prices, 0, bestPrices, 0, prices.length);
                split = BranchAndBound.chooseEdge(tree, forced);
            }
            // Passo decrescente e direção suavizada. Os filhos herdam o melhor vetor.
            double fraction = 1.0 - (double)k / iterations;
            long step = Math.max(1, Math.round((depth == 0 ? 20 : 5)*SCALE*fraction*fraction));
            for (int v=2; v<=g.n; v++) {
                int delta = tree.degree[v]-2;
                prices[v] += step*(7L*delta+3L*previous[v])/10;
                previous[v] = delta;
            }
            if ((k & 31) == 0) result.sampleHeap();
        }
        queue.add(new State(id, -Math.floorDiv(-best, SCALE), forced, banned, bestPrices, split, depth));
        result.maxQueue = Math.max(result.maxQueue, queue.size());
    }

    // Prim nas cidades 2..n, seguido das duas ligações da cidade 1.
    // As arestas obrigatórias têm prioridade e são conferidas ao final.
    private OneTree minimum(long[] prices, BitSet forced, BitSet banned, int[] mandatory) {
        OneTree tree = new OneTree(g.n);
        long[] key = new long[g.n+1];
        Arrays.fill(key, INF);
        int[] parent = new int[g.n+1];
        boolean[] used = new boolean[g.n+1];
        key[2] = 0;
        int accepted = 0;
        for (int i=2; i<=g.n; i++) {
            int u = 0;
            for (int v=2; v<=g.n; v++)
                if (!used[v] && key[v] < key[u]) u = v;
            if (u == 0) return null;
            used[u] = true;
            if (parent[u] != 0) {
                Edge e = edge[u][parent[u]];
                if (forced.get(e.id())) accepted++;
                tree.add(e);
            }
            for (int v=2; v<=g.n; v++) {
                if (used[v]) continue;
                long cost = weight(edge[u][v], prices, forced, banned, mandatory);
                if (cost < key[v]) {
                    key[v] = cost;
                    parent[v] = u;
                }
            }
        }
        Edge first = null, second = null;
        long low = INF, high = INF;
        for (Edge e : g.root) {
            long cost = weight(e, prices, forced, banned, mandatory);
            if (cost < low) {
                high = low;
                second = first;
                low = cost;
                first = e;
            } else if (cost < high) {
                high = cost;
                second = e;
            }
        }
        if (second == null) return null;
        tree.add(first);
        tree.add(second);
        if (forced.get(first.id())) accepted++;
        if (forced.get(second.id())) accepted++;
        return accepted == forced.cardinality() ? tree : null;
    }

    private long weight(Edge e, long[] prices, BitSet forced, BitSet banned, int[] mandatory) {
        if (forced.get(e.id())) return -INF;
        if (banned.get(e.id()) || mandatory[e.u()] == 2 || mandatory[e.v()] == 2) return INF;
        return e.cost()*SCALE + prices[e.u()] + prices[e.v()];
    }
}
