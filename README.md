# PCV simétrico com Branch and Bound

O Problema do Caixeiro Viajante (PCV) pede a rota de menor custo que sai de uma cidade, visita cada uma das outras uma vez e volta à origem. Nesta versão simétrica, ir de A para B custa o mesmo que voltar de B para A. O projeto mede quanto trabalho dois algoritmos exatos fazem para encontrar e provar o menor custo à medida que cresce o número de cidades.

## Comece por aqui

Para ver o projeto funcionando pela primeira vez, faça os passos 1 e 2. O teste usa 8 cidades e já entrega um CSV, um resumo e três gráficos. Para coletar dados de vários tamanhos, continue a partir do passo 3. Execute os blocos no mesmo terminal.

### 1. Preparar o ambiente

Você precisa de Git e Docker em um terminal Linux ou WSL, com o serviço Docker em execução. A imagem já inclui Java, Python e as dependências do analisador. Para baixar o projeto:

```sh
git clone https://github.com/EdsonDaSilvaLJ/PCV-simetrico.git
cd PCV-simetrico
```

Na pasta do Dockerfile, construa a imagem e crie o diretório que guardará a configuração, o plano e os resultados.

```sh
docker build -t pcv-bb .
mkdir -p resultados
```

### 2. Gerar e abrir os primeiros resultados

Após construir a imagem, copie o bloco inteiro no mesmo terminal. Ele cria uma pasta temporária dentro de `resultados/`, prepara apenas duas tentativas (mesma semente, uma por algoritmo) e usa o CSV gerado para criar os gráficos.

```sh
teste=$(mktemp -d "$PWD/resultados/teste-XXXXXX")
pcv_teste() {
  docker run --rm --user "$(id -u):$(id -g)" -v "$teste:/app/resultados" pcv-bb "$@"
}
pcv_teste configurar --sementes 1 --repeticoes 1
awk -F, 'NR == 1 || $1 == 8' "$teste/plano.csv" > "$teste/plano-8.csv"
mv "$teste/plano-8.csv" "$teste/plano.csv"
pcv_teste iniciar
csv=$(find "$teste" -name execucoes.csv -print -quit)
pcv_teste python3 analisador/analisar "resultados/${csv#"$teste"/}"
pasta="$(dirname "$csv")/analise"
printf 'Abra esta pasta no seu computador: %s\n' "$pasta"
ls "$pasta"
```

Abra a pasta exibida no terminal. Para conferir se os algoritmos chegaram à mesma resposta, abra o `execucoes.csv` na pasta imediatamente acima. Ele terá duas linhas de dados. Para 8 cidades, ambas devem mostrar `OPT` e o mesmo `custo`. Os tempos podem ser diferentes.

| Quero ver… | Arquivo dentro de `analise/` |
|---|---|
| Quantas tentativas terminaram ou atingiram o timeout e quais foram as médias | `resumo.csv` |
| Quanto tempo cada algoritmo levou | `tempo_ms.png` |
| Quantos nós cada algoritmo explorou | `nos_explorados.png` |
| Quantas execuções terminaram em cada tamanho | `concluidas.png` |

Com um único tamanho, cada algoritmo aparece como um ponto no gráfico. A bateria completa produz curvas por número de cidades.

### 3. Configurar a bateria completa

Para salvar ou alterar a configuração, execute o comando abaixo. Os valores mostrados são os padrões. As opções omitidas conservam os valores já configurados.

```sh
docker run --rm --user "$(id -u):$(id -g)" -v "$PWD/resultados:/app/resultados" pcv-bb configurar --sementes 5 --repeticoes 2 --forca-bruta sim --timeout-branch 0 --timeout-brute 10800
```

O comando gera `resultados/plano.csv`, com uma linha por tentativa. Use `--forca-bruta nao` para executar apenas Branch and Bound. Os dois timeouts são independentes, em segundos por tentativa. Zero desativa o respectivo limite. Com os padrões, o plano contém 1.200 tentativas: 60 tamanhos até 200 cidades × 5 sementes × 2 repetições × 2 algoritmos. Para atualizar um plano gerado pela versão anterior, reconstrua a imagem e rode `configurar` novamente antes de `iniciar`.

Na primeira tentativa com `TIMEOUT`, `OOM` (memória esgotada) ou `ERRO` de execução do algoritmo, o Java grava a linha no CSV e suspende esse algoritmo pelo restante da bateria. O outro continua nas tentativas previstas. Se ambos falharem, a bateria termina. O CSV e os gráficos contabilizam somente tentativas efetivamente executadas.

### 4. Iniciar a bateria e acompanhar o progresso

Para iniciar e acompanhar o experimento mesmo após fechar o terminal, use:

```sh
docker run -d --name pcv-experimento --user "$(id -u):$(id -g)" -v "$PWD/resultados:/app/resultados" pcv-bb iniciar
docker logs pcv-experimento
```

Use `docker ps --filter name=pcv-experimento` para verificar se a bateria continua rodando. Para esperar pelo término no terminal, use `docker wait pcv-experimento` (saída `0` indica sucesso). O log informa o caminho de `execucoes.csv`. Se ainda não existir plano, o Java gera o padrão. Cada início lê o plano desde a primeira linha e cria uma pasta de resultados própria. Para reutilizar o nome do container depois de analisar a bateria, use `docker rm pcv-experimento`.

### 5. Gerar os gráficos da bateria

O comando abaixo recupera do log o caminho do CSV desta bateria. Rode-o após o término para analisar o resultado completo. Se a bateria ainda estiver rodando, os gráficos refletem as linhas já gravadas. Execute o mesmo bloco novamente para atualizá-los.

```sh
csv=$(docker logs pcv-experimento | sed -n 's/^Resultados: //p' | tail -n 1)
docker run --rm --user "$(id -u):$(id -g)" -v "$PWD/resultados:/app/resultados" pcv-bb python3 analisador/analisar "$csv"
ls "$(dirname "$csv")/analise"
```

Fora do Docker, com as dependências de `analisador/requirements.txt` instaladas, use `python3 analisador/analisar caminho/do/execucoes.csv`.

## Repetir apenas o caso de 24 cidades

Na pasta do projeto, rode o bloco abaixo para reconstruir a imagem e testar a semente 1, repetição 1, somente com Branch and Bound e sem timeout. Uma pasta exclusiva preserva o plano e os CSVs anteriores.

```sh
docker build -t pcv-bb . &&
mkdir -p resultados &&
caso=$(mktemp -d "$PWD/resultados/teste24-XXXXXX") &&
printf '%s\n' 'cidades,semente,repeticao,algoritmo,timeout_segundos' '24,1,1,branch,0' > "$caso/plano.csv" &&
docker run --rm --memory=1g -e JAVA_TOOL_OPTIONS=-Xmx256m --user "$(id -u):$(id -g)" -v "$caso:/app/resultados" pcv-bb iniciar &&
cat "$caso"/bateria-*/execucoes.csv
```

Confira as colunas `status` e `custo`. O resultado esperado é `OPT` e `4285`. O tempo varia conforme a máquina.

A fila usa um orçamento estimado de 20% do heap Java, limitado a 128 MiB. Ao atingir esse orçamento, transfere blocos ordenados para arquivos temporários em disco. A busca escolhe o menor limitante global e desempata pela ordem de criação. Os arquivos são descartados ao fechar a fila. A troca reduz o consumo de RAM e pode aumentar o tempo de execução. Mantenha espaço disponível no diretório temporário do Java (por padrão, `/tmp` no container). Se o espaço livre cair abaixo de 512 MiB durante as verificações de escrita, a tentativa termina com `ERRO`.

## Comandos do projeto

| Comando | O que faz | Exemplo de argumentos após o nome da imagem |
|---|---|---|
| `configurar` | Salva os parâmetros e gera o plano de execuções. | `configurar --sementes 5 --repeticoes 2` |
| `iniciar` | Executa o plano e grava uma linha no CSV ao terminar cada tentativa. | `iniciar` |
| `python3 analisador/analisar` | Lê um CSV e gera o resumo e os três gráficos na pasta vizinha `analise/`. | `python3 analisador/analisar resultados/BATERIA/execucoes.csv` |

## Como o projeto funciona

**Do plano ao resultado.** O comando `configurar` cria o `plano.csv`, que lista as tentativas previstas. Ao executar `iniciar`, o Java lê cada linha, gera as cidades a partir da semente e calcula uma matriz de distâncias. Por exemplo, para 8 cidades, semente 1 e duas repetições, os dois algoritmos resolvem a mesma matriz quatro vezes ao todo. Trocar a semente gera outra instância. Repetir a semente permite medir a variação do tempo na mesma instância.

**Como o Branch and Bound decide o que explorar.** Imagine que já conhecemos uma rota de custo 120. Se conseguirmos provar que todas as rotas de um ramo custam pelo menos 125, podemos descartar esse ramo inteiro. O código começa sem uma rota conhecida e usa a **1-árvore mínima** para obter esse limite inferior:

1. Separa a cidade 1, conecta as demais por uma árvore de custo mínimo usando Kruskal e completa duas ligações com a cidade 1. Em cada ramo, respeita as arestas obrigatórias e proibidas. Toda rota válida tem essa estrutura, então o custo da 1-árvore mínima é um limite inferior para as rotas daquele ramo.
2. Retira da fila o ramo de menor limite. Se todas as cidades da 1-árvore têm exatamente duas ligações, ela já forma uma rota completa. O Java verifica o percurso e guarda seu custo.
3. Caso contrário, escolhe uma aresta de uma cidade com mais de duas ligações e cria dois subproblemas: um exige essa aresta e o outro a proíbe. Recalcula o limite de cada filho e descarta os inviáveis e os que já não podem melhorar a rota conhecida. Quando nenhum ramo restante pode melhorar o custo, a otimalidade está provada.

**Como a força bruta compara.** A força bruta fixa a cidade de partida, enumera as ordens de visita e avalia uma orientação de cada ciclo, pois o caminho inverso tem o mesmo custo. Quando ambos terminam com ótimo provado, seus custos devem coincidir, mesmo que encontrem rotas diferentes. A comparação experimental está no tempo, nos nós explorados e em quantas tentativas terminam dentro do limite.

**Onde ler o código.**

| Arquivo | O que procurar |
|---|---|
| [Main.java](src/main/java/pcv/Main.java) | `Experimento` monta o plano e grava o CSV. `Instance` gera a matriz. `BranchAndBound` conduz a busca, `OneTree` calcula o limite e `Benchmark` implementa a força bruta. |
| [Testes Java](src/test/java/pcv/) | Exemplos com solução conhecida, casos pequenos e comparação do custo ótimo com a força bruta. |
| [Analisador Python](analisador/analisar) | Lê `execucoes.csv`, agrupa as tentativas e produz o resumo e os gráficos. |
| [Dockerfile](Dockerfile) e [run_all.sh](run_all.sh) | O primeiro monta o ambiente com Java e Python. O segundo encaminha o comando do container ao programa correspondente. |

## Metodologia

- Tamanhos de 0 a 20 com passo 1, de 22 a 30 com passo 2 e de 35 a 200 com passo 5. Para 0 e 1 cidade o custo é zero. Para 2 cidades o custo inclui ida e volta.
- Para cada tamanho e semente (de 1 até o total configurado), o Java sorteia coordenadas e arredonda as distâncias euclidianas para inteiros. Todas as repetições e ambos os algoritmos usam a mesma matriz.
- Para cada repetição, executa primeiro Branch and Bound, depois força bruta se habilitada e ainda ativa. A enumeração fixa a origem e avalia apenas uma orientação de cada ciclo. Um timeout preserva a melhor rota encontrada até então, quando disponível. O limite é verificado durante a busca.
- Uma thread dedicada grava e descarrega cada linha do CSV enquanto a próxima tentativa calcula. O CSV inclui identificação, limite de tempo, status, custo, rota, duração, contagem de nós e métricas de busca. Nos resultados parciais um custo preenchido indica uma rota encontrada, cuja otimalidade ainda não foi provada.
- Os nós explorados pela força bruta são chamadas da enumeração. No Branch and Bound são subproblemas retirados da fila e expandidos. A coluna de memória mede uso amostrado do heap da JVM.
- O analisador cria a pasta `analise` ao lado do CSV com resumo por tamanho e algoritmo, médias das execuções concluídas e três gráficos em escala linear (tempo, nós explorados e quantidade concluída). Onde ambos foram executados, as curvas de tempo e nós comparam as tentativas pareadas que ambos concluíram. Os timeouts entram na contagem do resumo.

## Testar 100 cidades com Held–Karp

Depois de construir a imagem com `docker build -t pcv-bb .`, rode o bloco na raiz do projeto. Ele cria um plano separado para a semente 1 com uma repetição e timeout de 30 segundos. O custo ótimo esperado é 8083.

```sh
mkdir -p resultados
teste=$(mktemp -d "$PWD/resultados/hk-XXXXXX")
printf '%s\n' 'cidades,semente,repeticao,algoritmo,timeout_segundos' '100,1,1,branch,30' > "$teste/plano.csv"
docker run --rm --user "$(id -u):$(id -g)" -e JAVA_TOOL_OPTIONS="-Xmx256m -Dpcv.heldKarp=true" -v "$teste:/app/resultados" pcv-bb iniciar
cat "$teste"/bateria-*/execucoes.csv
```

A opção `-Dpcv.heldKarp=true` ativa a variante experimental para as linhas `branch` do plano. O CSV identifica esses resultados como `branch_hk`. Para usar o método padrão com fila em disco, omita a opção.

A variante usa Prim para calcular a 1-árvore com preços ajustados por subgradientes. Mantém a partição por inclusão e exclusão de arestas e a seleção pelo menor limite. A fila dessa variante fica em memória. Cada nó pode exigir vários cálculos de 1-árvore e a busca pode provar o ótimo já na raiz. Veja [Held e Karp (1970)](https://doi.org/10.1287/opre.18.6.1138).

## Comparar os dois modos no mesmo plano

Na pasta do projeto, reconstrua a imagem com `docker build -t pcv-bb .`.
Os comandos abaixo usam o plano atual em `resultados/plano.csv` e criam um CSV por execução.

### Kruskal com fila em disco

```sh
docker run --rm --memory=1g --user "$(id -u):$(id -g)" -e JAVA_TOOL_OPTIONS="-Xmx256m -Dpcv.heldKarp=false" -v "$PWD/resultados:/app/resultados" pcv-bb iniciar
```

### Held–Karp

```sh
docker run --rm --memory=1g --user "$(id -u):$(id -g)" -e JAVA_TOOL_OPTIONS="-Xmx256m -Dpcv.heldKarp=true" -v "$PWD/resultados:/app/resultados" pcv-bb iniciar
```

O CSV identifica os modos como `branch` e `branch_hk`. Execute um comando por vez.
Para rodar somente Branch and Bound, gere o plano antes com `configurar --forca-bruta nao`.
O `-Xmx` limita o heap Java. O limite do container também abrange a memória usada fora do heap.
