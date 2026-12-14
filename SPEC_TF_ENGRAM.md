# Especificación técnica TF-Engram

## Alcance y trazabilidad

Este documento resume `TF-Engram: A Train-Free Engram with SSD-Backed Memory for Large Language Models` (arXiv:2607.07388, 8 de julio de 2026). Las afirmaciones de diseño confirmadas por el paper se marcan como `[PAPER]`. Los puntos de implementación que el paper no especifica con suficiente detalle se marcan como `[SUPUESTO DE INGENIERÍA]`. Las fórmulas propuestas son formulaciones PyTorch limpias y reproducibles, no afirmaciones atribuidas al paper.

## 1. Minado offline de frases y representación almacenada

`[PAPER]` El corpus puede combinar texto general, enciclopédico y científico (FineWeb-Edu, Wikipedia, C4 English, arXiv y PubMed en la evaluación). El proceso comienza extrayendo expresiones candidatas: bigramas, trigramas, entidades nombradas, términos técnicos, conceptos científicos, nombres de organizaciones y frases específicas de dominio.

`[PAPER]` La selección puede usar frecuencia, asociación estadística, reconocimiento de entidades o filtros de corpus. El objetivo es elegir unidades semánticas reutilizables, no enumerar todas las secuencias posibles de tokens.

`[PAPER]` Para cada frase `phi_i`, el paper define:

- tokenización con el tokenizer del modelo objetivo: `tau_i = Tokenizer(phi_i)`;
- codificación semántica con un encoder congelado: `e_i = E(phi_i)`;
- en su implementación, el encoder fue `Qwen3-Embedding`;
- almacenamiento de una entrada con texto/frase, identificador de frase, tokens, embedding semántico, longitud, frecuencia, confianza, tier y offset físico.

`[PAPER]` La tabla usa un índice de dos niveles: `token prefix -> phrase id -> memory address`. Durante inferencia se obtiene una lista compacta de candidatos y se verifica solo esa lista, en vez de escanear toda la tabla.

`[PAPER]` Si varias frases coinciden, propone selección determinista por coincidencia más larga. El desempate puede usar frecuencia, confianza semántica o prioridad del corpus. Si se conservan varias coincidencias, el paper propone agregarlas con pesos determinados por longitud, frecuencia o confianza:

```text
e_phi = sum(alpha_i * e_i, i in P_t)
```

`[SUPUESTO DE INGENIERÍA]` Ningún umbral exacto de frecuencia, métrica estadística, longitud máxima, tamaño mínimo de corpus ni algoritmo NER concreto se publica como una especificación cerrada. Para una replica limpia conviene:

1. extraer n-grams `n=2..4` por secuencia de espacios/puntuación normalizada;
2. contar frecuencia documental y frecuencia de corpus;
3. filtrar por soporte mínimo configurable, longitud mínima/máxima de tokens y estabilidad de tokenización;
4. descartar duplicados por secuencia normalizada y retener el candidato con mayor soporte;
5. opcionalmente añadir entidades/terminología con NER antes de estos filtros.

`[SUPUESTO DE INGENIERÍA]` La representación que conviene guardar en disco no es un vector mezclado por capa ni una embedding del modelo objetivo sin proyección. La entrada mínima debería ser un registro binario con clave `tau_i`, metadatos compactos y `e_i` en float16. Si el embedding externo de 1024 dimensiones se usa como implementación de referencia, un vector FP16 cuesta 2048 bytes por entrada; con metadatos adicionales estimados, el paper reporta 215.86 GB para 100M entradas con vectores 1024-D FP16.

## 2. Compuerta residual e inyección

`[PAPER]` Para Engram genérico, el paper confirma la forma abstracta:

```text
m_t = sum(alpha_i * v_i, i in N(q_t))
h'_t = h_t + g_t * m_t
```

Aquí `h_t` es el estado oculto del Transformer, `m_t` es la señal agregada de memoria, `g_t` controla cuánto afecta esa señal y `h'_t` es el estado aumentado. El paper dice que `g_t` puede ser escalar, vector o función aprendida de `h_t` y de la memoria; no publica la ecuación numérica, rangos, normalización, ni si es una compuerta aprendida o fija.

`[SUPUESTO DE INGENIERÍA]` Fórmula estándar más limpia para una replica en PyTorch:

```python
# h: [B, T, d]
# m: [B, T, d]
projected_m = m_proj(m)
gate = sigmoid(gate_proj(torch.cat([h, projected_m], dim=-1)))
h_prime = h + gate * projected_m
```

Opciones definibles según configuración:

- compuerta escalar por token: `gate_proj` produce `[B,T,1]`;
- compuerta vectorial por canal: `gate_proj` produce `[B,T,d]`;
- normalización recomendada antes de sumar si las escalas difieren: `m_norm = F.normalize(projected_m, p=2, dim=-1) * scale`;
- el paper habla de `memory injection scale` como parámetro sensible, pero no da su ecuación ni rango exacto.

Una implementación inicial simple y determinista puede usar:

```python
s = float(gamma)
g = torch.sigmoid(gate_proj(torch.cat((h, m), dim=-1)))
h_prime = h + s * g * m
```

No se debe afirmar que `gamma`, `sigmoid`, `gate_proj` o `m_proj` pertenecen al paper TF-Engram: son decisiones de ingeniería marcadas como supuestas. En particular, el paper no confirma la ecuación exacta de `g_t` ni el escalado exacto.

## 3. Capa early-exit, Top-K y agregación ponderada

`[PAPER]` Para un modelo con `L` capas, el paper coloca una cabeza auxiliar cerca del final en `L-r`, donde `r` es el número de capas restantes. La cabeza puede reutilizar una proyección congelada derivada del modelo o recibir una pequeña calibración con el objetivo next-token, sin actualizar backbone ni tabla.

`[PAPER]` Fórmula confirmada:

```text
p_early(x_{t+1} | x<=t) = softmax(W_pref h^(L-r)_t)
T_early_t = TopK(p_early(x_{t+1} | x<=t))
Q_t = {phi_i | tau_i in M(T_early_t)}
T_hide ~= T_compute(L-r+1,...,L)
```

La distribución early-exit se usa solo para planificar prefetch. El LM head original sigue produciendo el token final después de todas las capas.

`[PAPER]` Los valores `r` y `Top-K` son parámetros de sistema; no existe un único valor universal confirmado para todos los modelos. En el experimento Qwen3-0.6B se fijó la capa 8 como mejor compromiso al usar una tabla de 100M entradas y `Top-K=64`. El paper no establece claramente si el índice 8 corresponde a L−r, a la capa absoluta o a un reindiceado del experimento; por tanto, para Qwen2.5-0.5B se debe inferir y calibrar `L-r` en el número real de capas.

`[PAPER]` Los resultados reportados sobre prefetch Top-K son: Top-16, Top-64 y Top-128. En la tabla de overhead, Top-64 alcanzó 460.3 tokens/s y Top-128 alcanzó 462.4 tokens/s; sin prefetch fueron 439.2 tokens/s frente a 481.2 tokens/s del baseline.

`[PAPER]` Prioridad de prefetch:

```text
s_i = p_i * r_i * c_i
```

donde `p_i` representa la probabilidad del camino previsto, `r_i` estima la utilidad de la frase y `c_i` representa el beneficio esperado de traerla desde su tier actual.

`[SUPUESTO DE INGENIERÍA]` Una agregación ponderada limpia para la replica es:

```python
weights = softmax(logits_neighbor / temperature, dim=0)
m_t = torch.sum(weights[:, None] * v_matches, dim=0)
```

También puede combinarse con señales como frecuencia y longitud:

```python
weights = alpha * softmax(topk_probs, dim=0)
weights = weights * (length_factor * frequency_factor)
weights = weights / weights.sum().clamp_min(1e-12)
m_t = sum(weights[:, None] * embeddings, dim=0)
```

El paper permite pesos por longitud/frecuencia/confianza, pero no publica una normalización exacta ni una función cerrada. Por ello se deben declarar como supuestos.

## 4. Caché GPU -> DRAM -> SSD

`[PAPER]`

- GPU cache: entradas calientes, baja latencia, reserva para pesos, KV cache, activaciones, buffers y las frases más frecuentes.
- Host DRAM: caché tibia, metadatos y staging a GPU.
- NVMe SSD: tabla completa y cola larga de entradas frías.

`[PAPER]` El lookup pasa por GPU, luego DRAM y luego SSD. Las entradas pueden almacenarse en páginas/bloques para recuperar vectores cercanos y metadatos juntos. La política puede considerar frecuencia, recencia, longitud, prioridad de dominio y confianza de prefetch.

`[PAPER]` Se permite memory-mapped files o I/O asincrónico. No prescribe LMDB ni `numpy.memmap` como formato obligatorio.

### Comparación práctica para Python

`[SUPUESTO DE INGENIERÍA]`

- `numpy.memmap`: mejor opción inicial para el vector store. Permite arrays contiguos con offset fijo, carga paginada por el sistema operativo y acceso aleatorio desde CPU sin una copia completa del archivo. Es apropiado para vectores densos FP16/FP32 y metadatos paralelos. La desventaja es que el índice lógico y el control de caché deben implementarse separadamente.
- `lmdb`: apropiado para pares clave-valor con claves variables, inserts frecuentes y lookup por frase/ID. Es portable y ofrece transacciones y caché del OS. Para arrays densos muy grandes puede añadir overhead de objetos y de estructura, y no ofrece la semántica directa de un array numérico contiguo.
- `mmap` directo: útil como capa base, pero en Python conviene envolverla con estructuras binarias de longitud fija o LMDB. No ofrece un índice transaccional por sí solo.

`[SUPUESTO DE INGENIERÍA]` Diseño recomendado para la replica: un archivo `vectors.fp16.memmap` con formato `[N,d]` de float16, más un archivo LMDB para el índice `token-prefix/phrase-id -> offset/metadatos`; los bloques cercanos pueden agruparse por prefijo o dominio. Esto combina acceso vectorial cero-copia/pre-cargado para la SSD con un índice clave-valor. Para el primer prototipo, un índice Python/NumPy no concurrente puede preceder a LMDB.

## 5. Resumen de hechos confirmados versus supuestos

Confirmado por el paper:

- construcción offline, no entrenada en el backbone;
- corpus y encoder externos congelados;
- tabla frase-específica, sin hash-compression obligatoria;
- jerarquía GPU/DRAM/SSD;
- índice prefijo de tokens -> ID de frase -> dirección;
- early exit en `L-r`;
- distribución early-exit por softmax y Top-K;
- prefetch asincrónico mientras se ejecutan las capas restantes;
- prioridad `s_i=p_i*r_i*c_i`;
- beneficio cualitativo del prefetch y mejores resultados a 100M entradas/Layer 8/Top-64 en su configuración.

No confirmado con una especificación matemática exacta:

- algoritmo exacto de selección y umbrales de mining;
- ecuación exacta de `g_t`, su rango y normalización;
- escalado exacto de `h_t + g_t*m_t`;
- fórmula exacta de pesos `alpha_i` al agregar frases;
- valor de `r` universal y correspondencia exacta de índices;
- valor único de Top-K universal;
- fórmula exacta de normalización de embeddings para inyección;
- formato binario obligatorio.

Todos los detalles anteriores se han marcado como `[SUPUESTO DE INGENIERÍA]` y pueden implementarse usando las fórmulas PyTorch propuestas como base verificable.

## 6. Compuerta dinámica de Experimento 3

`[SUPUESTO DE INGENIERÍA]` La replica añade una ancla normalizada `k_t=h_base/||h_base||2` y un residual `m_t=h_ctx-h_base` asociados al mismo `row_id`:

```text
sim(h_t,k_t) = (h_t · k_t)/(||h_t||₂||k_t||₂)
g_t = sigmoid(smoothness * (sim - tau))
h'_t = h_t + g_t*m_t
```

Para el experimento inicial usamos `tau=0.85` y `smoothness=12`. Esta fórmula es una decisión de implementación no publicada por TF-Engram; el paper confirma que `g_t` puede ser escalar, vectorial o una función aprendida, pero no fija una ecuación exacta.

---

## 7. Referencias técnicas

- Ma, Huang, Jiang y Shao, “TF-Engram: A Train-Free Engram with SSD-Backed Memory for Large Language Models”, arXiv:2607.07388, versión 1 (2026).
- DeepSeek Engram: el paper cita Engram-style memory como una vía auxiliar que almacena patrones en una tabla y los inyecta en estados ocultos, y describe designs previos con slots/valores aprendidos o hash-compressed. Los detalles más profundos del paper de DeepSeek no aparecen en el resumen público de TF-Engram y no se han inventado aquí.
