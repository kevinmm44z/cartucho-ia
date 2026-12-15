# CARTUCHO-ENGRAM (TF-Engram)

![Banner de CARTUCHO-ENGRAM](assets/hero_banner.png)

[![Python](https://img.shields.io/badge/Python-3.10%2B-3776AB?logo=python&logoColor=white)](https://www.python.org/)
[![PyTorch](https://img.shields.io/badge/PyTorch-2.x-EE4C2C?logo=pytorch&logoColor=white)](https://pytorch.org/)
[![Licencia](https://img.shields.io/badge/Licencia-MIT-00E676)](LICENSE)
[![Paper](https://img.shields.io/badge/Paper-arXiv%3A2607.07388-00E5FF)](https://arxiv.org/abs/2607.07388)
[![Formato](https://img.shields.io/badge/Formato-SQLite%20%2B%20float16-FFD740)](docs/TECHNICAL_REPORT.md)

## 📲 Descarga directa (Android 10–16, `arm64-v8a`)

[![Descargar APK](https://img.shields.io/badge/%E2%AC%87%20Descargar%20APK-v0.5.1-00E5FF?style=for-the-badge&logo=android&logoColor=white)](https://github.com/kevinmm44z/cartucho-ia/releases/download/v0.5.1/app-debug.apk)

**Enlace directo:** <https://github.com/kevinmm44z/cartucho-ia/releases/download/v0.5.1/app-debug.apk>

- Release: [Cartucho IA v0.5.1 (Android APK)](https://github.com/kevinmm44z/cartucho-ia/releases/tag/v0.5.1)
- Tamaño: ~76 MB (APK debug, incluye `llama.cpp` b4500 y el cartucho Kyberos precargado).
- Requisitos: Android 10 o superior (API 29+) en un dispositivo `arm64-v8a`.
- El APK está firmado con la clave de depuración, por eso Android pedirá permiso para instalar apps desconocidas.

## 🧪 Cómo probar la app en 3 pasos

1. **Descargar e instalar.** Abre el enlace anterior desde el teléfono, descarga `app-debug.apk` e instálalo. Si Android lo pide, acepta **"Instalar apps desconocidas"** para tu navegador o gestor de archivos.
2. **Descargar un modelo.** Abre la pestaña **Biblioteca** y toca **Descargar** en **Qwen2.5-0.5B-Instruct (~400 MB)**. Al terminar la descarga se importa y se carga solo; el botón pasa a **Activo**. Conviene usar Wi-Fi.
3. **Chatear con el cartucho.** Ve a **Chat**, donde ya está precargado el cartucho **Kyberos Manual** (*Núcleo Kyberos MK-IV*):
   - Toca uno de los **chips rápidos** (por ejemplo, *¿Cuál es el consumo nominal del Núcleo Kyberos MK-IV?*) y envía el mensaje. Los chips aparecen cuando el campo de texto está vacío.
   - Activa y desactiva el **switch del cartucho (ON / OFF)**, arriba a la derecha, y repite la misma pregunta para comparar las respuestas con y sin memoria.
   - Toca la **barra superior del monitor** (`⚡ … tok/s · ctx · hits Flash · g_t`) para expandir el **Monitor de tokens**: velocidad (`tok/s`), contexto usado (`ctx`), aciertos de memoria (`hits Flash`) y apertura de la compuerta (`g_t`).

> **Extra: pestaña Forja.** Desde **Forja** puedes compilar tus propios cartuchos `.engram` directamente en el teléfono a partir de archivos `.txt`, `.md` o `.pdf`.

## ¿Qué es CARTUCHO-ENGRAM?

CARTUCHO-ENGRAM es una réplica abierta y verificable del sistema descrito en el paper **TF-Engram: A Train-Free Engram with SSD-Backed Memory for Large Language Models** ([arXiv:2607.07388](https://arxiv.org/abs/2607.07388)).

Convierte documentos reales, como PDF, Markdown o texto plano, en un **cartucho de memoria portable** con extensión `.engram`. Este cartucho contiene vectores pequeños calculados fuera del modelo y guardados en disco. Durante una conversación, el modelo puede recuperar esos vectores y añadirlos a sus estados internos sin incluir el documento completo dentro del prompt.

No se cambian los pesos del modelo. No se hace fine-tuning. No se enseñan datos al Transformer mediante una fase de entrenamiento neuronal adicional. El modelo utilizado sigue siendo el mismo `Qwen2.5-0.5B` descargado desde Hugging Face; lo que cambia durante nuestra prueba es una trayectoria lateral de memoria calculada a partir de documentos.

## ¿Qué problema resuelve?

Normalmente existen tres formas de especializar una IA pequeña:

### Fine-tuning

Se siguen los pesos del modelo con nuevos datos y se ejecutan muchos pasos de optimización.

Ventajas:

- Puede obtener resultados fuertes en una tarea específica.
- Integra el conocimiento dentro de la red neuronal.

Desventajas:

- Necesita GPU potente, tiempo de entrenamiento y electricidad.
- Puede olvidar comportamientos previos o degradar capacidades generales.
- Cada actualización crea otro conjunto de pesos especializado.
- Cambiar el documento exige volver a entrenar o repetir una adaptación.

### RAG tradicional

Se busca texto relevante en una base de datos y se copia dentro del prompt.

Ventajas:

- No modifica los pesos del modelo.
- Permite actualizar información mediante un índice externo.

Desventajas:

- El texto recuperado ocupa tokens del contexto.
- El Transformer debe leer esos tokens adicionales con atención completa.
- El resultado depende de cómo se divide el documento y de la calidad del buscador.
- Cada solicitud puede cargar fragmentos grandes o ambiguos.

### Cartucho-Engram

Se construye memoria vectorial en disco y se recupera solo la representación útil.

Ventajas demostradas en el proyecto:

- 0 pesos entrenados por el cartucho.
- 0 tokens extra de texto documental dentro del prompt.
- Actualización mediante recompilación del documento.
- Memoria portátil basada en SQLite y vectores `float16` planos.
- Compatible con una arquitectura futura Android/Kotlin/C++ mediante `mmap`.

Es importante señalar el límite: este sistema funciona como una memoria especializada lateral. No sustituye el razonamiento complejo aprendido por fine-tuning ni garantiza respuestas correctas si no existe un residuo relevante o si la compuerta decide que el contexto no coincide.

## ¿Qué significa realmente “abrir” o “inyectar” memoria?

El modelo no abre una caja para intercambiar sus pesos originales. Los pesos de `Qwen2.5-0.5B` permanecen congelados durante todas las pruebas.

Cada paso de inferencia produce estados ocultos:

$$
h_t \in \mathbb{R}^{896}
$$

Cada vector representa, en una dimensión interna del Transformer, el significado parcial observado hasta el token actual. CARTUCHO-ENGRAM crea un vector adicional:

$$
m_t = h_{ctx}[t] - h_{base}[t]
$$

El vector `m_t` intenta representar la diferencia entre:

- `h_base[t]`: cómo interpretó el modelo el manual sin el autocontexto completo.
- `h_ctx[t]`: cómo interpretó el modelo el contenido cuando pudo ver el manual completo en una segunda pasada.

La última capa modifica su salida residualmente:

$$
h'_t = h_t + g_t \cdot m_t
$$

Donde:

- `h_t` es el estado oculto actual del modelo base.
- `m_t` es el recuerdo guardado en el cartucho.
- `g_t` es una compuerta escalar entre 0 y 1.
- `h'_t` es el estado nuevo que pasa hacia el cabezal final de lenguaje.

Esto no modifica los pesos matriciales del modelo. El vector se suma solamente a la activación del último decoder antes de calcular logits. Por eso el modelo puede responder con conocimiento nuevo sin copiar el manual al prompt ni ejecutar un entrenamiento.

## ¿Cómo se calculó la memoria en los experimentos reales?

La réplica comenzó con hechos artificiales para comprobar la mecánica, y después agregó documentos Markdown reales para medir perplejidad.

### Primera fase: hechos inventados

Se construyeron diez hechos ficticios que el modelo nunca había visto, por ejemplo:

- Código secreto del servidor Alpha: `8842-Zeta`.
- Llave del laboratorio Noxium: `Violeta-731`.
- Señal de la estación Orbis: `verde-doble-909`.

El modelo base falló los diez hechos. El cartucho síncrono acertó 10 de 10. Esto confirmó que el residuo podía modificar el siguiente token aunque el modelo no hubiera sido reentrenado.

### Segunda fase: compuerta residual

Una inyección permanente podría corromper preguntas normales o prefijos accidentales. Por eso se calculó una similitud de coseno con una anchora guardada:

$$
\mathrm{sim}(h_t,k_t)=\frac{h_t\cdot k_t}{\lVert h_t\rVert\lVert k_t\rVert}
$$

Luego se aplicó una sigmoide suave:

$$
g_t=\sigma(s(\mathrm{sim}-\tau))
$$

En el experimento principal, la calibración inicial fue `tau=0.94` y `smoothness=25`. Después de la doble pasada documentada se utilizó `tau=0.88` y `smoothness=20`.

### Resultado de seguridad de la compuerta

| Situación | Similitud media | Apertura media de `g_t` | Resultado |
|---|---:|---:|---|
| Hechos guardados en el SSD | 0.9999 | 0.8580 | 9/10 aciertos |
| Preguntas normales | 0.0000 | 0.0000 | 0% degradación |
| Colisión forzada | 0.4634 | 0.0384 | 0 fugas de código inventado |

Esto no demuestra que la compuerta sea perfecta. Sí demuestra que, en los casos medidos, el residuo quedaba casi cerrado para contextos normales y colisiones accidentales.

### Tercera fase: documento real

Se creó un manual técnico ficticio de 554 palabras llamado `data/sample_manual.md`. Contenía un dispositivo inventado llamado Núcleo Kyberos MK-IV, con consumo eléctrico, PIN de mantenimiento, frecuencia, voltaje, comandos y otras especificaciones.

La ingesta produjo una fragmentación real y dos pasadas por cada chunk:

#### Pasada base

El texto original se ejecuta una sola vez por el modelo:

```text
H_base = última_capa(chunk_ids)
```

Se calcula la pérdida de predicción de cada token. Los tokens que el modelo puede predecir con poca sorpresa pueden considerarse redundantes; los tokens sorprendentes son candidatos más interesantes.

#### Pasada con contexto propio

Para resolver el bloqueo causal del Transformer autorregresivo, se construyó:

```text
double_ids = chunk_ids + sep_ids + chunk_ids
```

Los tokens de `sep_ids` son `\n\n`. Después se ejecutó un único forward sobre esta secuencia y se extrajo la segunda copia:

```text
H_ctx = H_double[-len(chunk_ids):]
```

La segunda copia pudo ver la primera copia completa del chunk. Por eso conoce el contenido de la otra presencia del documento.

Para cada posición informativa:

$$
m_t = H_{ctx}[t]-H_{base}[t]
$$

$$
k_t=\frac{H_{base}[t]}{\lVert H_{base}[t]\rVert_2}
$$

Se guardaron como máximo prefijos de 4 y 3 tokens. Ya no se usan bigramas, porque los prefijos de dos tokens producen muchas colisiones con frases comunes como “es de”.

## Flujo completo explicando paso a paso

![Arquitectura detallada](assets/architecture_flow.png)

### 1. Lectura del documento

El CLI encuentra archivos `.txt`, `.md` y `.pdf`. Los extrae, limpia espacios repetidos y divide los párrafos en chunks cercanos a 60–120 tokens.

### 2. Primera pasada del chunk

El chunk completo entra al modelo base congelado. Se capturan todos los hidden states de la última capa:

```text
H_base[t] para cada token t
```

También se calculan pérdidas por token para seleccionar posiciones informativas.

### 3. Segunda pasada del self-context

El chunk se duplica con un separador:

```text
[chunk] + [separador] + [chunk]
```

La segunda copia puede observar la primera copia en atención causal. Se toma solo esa segunda copia:

```text
H_ctx[t]
```

### 4. Diferencia residual

La diferencia entre las dos interpretaciones produce `m_t`. La anchora `k_t` representa el estado normal del modelo y permite medir compatibilidad durante inferencia.

### 5. Construcción del prefijo

Para cada posición informativa se construyen prefijos de 4 y 3 tokens:

```text
chunk[pos-3:pos+1]  # 4-grama
chunk[pos-2:pos+1]  # 3-grama
```

Ambos prefijos apuntan al mismo `row_id`. Así no se duplican los vectores en `vectors.bin` ni `keys.bin`.

### 6. Búsqueda durante el chat

El `Embed Pre-Hook` observa los `input_ids` reales. A diferencia de un hook colocado en la última capa, sí puede ver el texto completo durante prefill y cada nuevo token generado durante KV-cache.

El motor intenta primero los últimos 4 tokens y después los últimos 3 tokens si no encuentra coincidencia.

### 7. Comparación con el estado actual

El último hidden state `h_t` se compara con `k_t` mediante coseno:

$$
\mathrm{sim}=\cos(h_t,k_t)
$$

Si la compatibilidad es baja, la compuerta produce un valor cercano a cero y evita la mayoría de la inyección.

### 8. Aplicación residual

Si se encuentra un recuerdo compatible:

$$
h'_t=h_t+g_t m_t
$$

El resultado atraviesa el mismo LM head original. No se reemplazan parámetros ni se añaden documentos al prompt.

## Arquitectura de hardware utilizada

Los experimentos verificables se ejecutaron en:

| Componente | Valor real |
|---|---|
| Sistema | macOS Apple Silicon |
| CPU / arquitectura | Apple M1, arm64 |
| RAM reportada | 8 GB de memoria unificada |
| Aceleración | Apple MPS |
| Modelo | `Qwen/Qwen2.5-0.5B` |
| Transformer | 24 capas, `hidden_size=896` |
| Modo | `eval()` y `torch.no_grad()` |
| Generación | determinista, `do_sample=False` |

El modelo base fue cargado en modo evaluación y ejecutado sobre MPS. Los resultados no son simulaciones ni datos teóricos.

## Resultados reales del Experimento 2

Se construyó un cartucho pequeño con hechos inventados y se midió la generación de 20 tokens.

| Configuración | Resultado |
|---|---|
| Modelo base | 0/10 hechos inventados |
| Cartucho SSD síncrono | 10/10 hechos inventados |
| Filas residuales | 67 |
| Tamaño pequeño del cartucho | 253 KiB |

El modelo base no conocía los códigos, nombres y fechas ficticios. El cartucho sí pudo modificar la generación en las posiciones de coincidencia.

## Resultados reales del Experimento 3

Se midió una compuerta residual con `tau=0.94` y `smoothness=25`.

| Bloque | Similitud media | `g_t` medio | Resultado |
|---|---:|---:|---|
| Hechos guardados | 0.9999 | 0.8580 | 9/10 aciertos |
| Preguntas normales | 0.0000 | 0.0000 | 0% degradación |
| Colisión forzada | 0.4634 | 0.0384 | 0 fugas de código |

Las preguntas normales produjeron exactamente las mismas respuestas con el hook activo e inactivo.

![Validación de compuerta y memoria](assets/benchmark_gating_and_ram.png)

## Resultados reales del Experimento 4

Se construyó un cartucho sintético de 104.41 MiB en disco y se comparó:

| Configuración | Aciertos | ms por token | RAM RSS |
|---|---:|---:|---:|
| Modelo base | — | 25.803 | 211.61 MiB |
| SSD síncrono | 10/10 | 36.197 | 164.83 MiB |
| Early-Exit + caché async | 9/10 | 39.331 | 77.91 MiB |

Resultados de caché predictiva:

- 62 aciertos de caché.
- 58 fallos de caché.
- 51.67% tasa de acierto.

![Desacoplamiento SSD-RAM](assets/benchmark_gating_and_ram.png)

Nota honesta: en un cartucho de aproximadamente 100 MiB, el trabajo adicional del `lm_head` Early-Exit puede pesar más que el beneficio de solapar acceso SSD. El mecanismo puede volverse más relevante cuando la memoria supera varios gigabytes y el costo de lectura o movimiento domina la ejecución local.

## Resultado real de ingesta doble pasada

Se usó el documento `data/sample_manual.md`, con 554 palabras sobre un dispositivo ficticio llamado Núcleo Kyberos MK-IV.

El fragmento medido fue:

```text
La unidad Kyberos MK-IV consume 312 vatios y usa una fuente nominal de 48 voltios.
```

| Medición | Resultado |
|---|---:|
| PPL modelo base | 97.686 |
| PPL cartucho | 34.808 |
| Mejora relativa | -64.4% |
| Tiempo de compilación | 8.07 segundos |
| Tamaño final del cartucho | 2.341 MiB |
| Candidatos encontrados | 969 |
| Vectores guardados | 663 |
| Posiciones filtradas | 31.58% |
| Tokens extra en el prompt | 0 |

![Curva de perplejidad](assets/benchmark_ppl.png)

### Barrido de fuerza residual `alpha`

| Alpha | PPL | Hits en PPL | Similitud media | `g_t` medio |
|---:|---:|---:|---:|---:|
| 0.25 | 65.695 | 11 | 0.9199 | 0.6698 |
| 0.50 | 47.043 | 11 | 0.9199 | 0.6698 |
| 0.75 | 38.331 | 11 | 0.9199 | 0.6698 |
| 1.00 | 34.808 | 11 | 0.9199 | 0.6698 |

Mayor fue el alpha probado, menor fue la PPL. En este manual, `alpha=1.00` fue el mejor punto.

## Respuestas verificadas sobre el documento

### Consumo nominal

Prompt:

```text
El consumo nominal del Núcleo Kyberos MK-IV es
```

Resultado base:

```text
El consumo nominal del Núcleo Kyberos MK-IV es de 1000000000
```

Resultado con cartucho:

```text
El consumo nominal del Núcleo Kyberos MK-IV es de 1.200.000 euros
```

Los dos resultados siguen incluyendo un dato erróneo o inventado por el modelo; el experimento demuestra que la salida cambia, pero no garantiza precisión factual general.

### PIN de mantenimiento

La salida base y la salida con cartucho fueron prácticamente idénticas. Hubo una coincidencia durante generación, pero el residuo no logró reemplazar la respuesta por el PIN exacto.

### Frecuencia principal

Resultado base:

```text
La frecuencia principal del Núcleo Kyberos MK-IV es de 100 Hz
```

Resultado con cartucho:

```text
La frecuencia principal del Núcleo Kyberos MK-IV es de 1.200 Hz
```

Esto muestra que la memoria puede mover la generación hacia valores de tipo documental, aunque todavía existen errores numéricos en la réplica actual.

## Anatomía del formato `.engram`

Una carpeta portable contiene exactamente:

```text
manual.engram/
├── manifest.json
├── index.sqlite
├── vectors.bin
└── keys.bin
```

### `manifest.json`

Guarda metadatos legibles:

- Modelo utilizado.
- Dimensión oculta.
- Tipo de dato.
- Tamaño de ventana.
- Número de vectores.
- Archivos fuente.
- Fecha de creación.

### `index.sqlite`

Contiene una tabla sencilla:

```sql
CREATE TABLE engram_index (
    prefix BLOB PRIMARY KEY,
    row_id INTEGER
);
```

SQLite está disponible en Android y iOS de forma nativa. No es necesario leer los vectores con Python.

### `vectors.bin`

Es un archivo plano con filas consecutivas de 896 valores `float16`. Cada fila representa `m_t`.

### `keys.bin`

Es otro archivo plano con el mismo número de filas. Cada fila representa `k_t`, normalizado para calcular coseno.

No se usa Pickle. No se usa JSON para los vectores. No se usa PyTorch serialization. El formato fue diseñado para leer memoria por offset fijo, realizar `mmap` y minimizar conversiones.

## Quickstart en 60 segundos

### Crear el entorno

```bash
python3 -m venv venv
source venv/bin/activate
python -m pip install -e .
```

### Construir un cartucho

```bash
tf-engram build ./data --out ./data/manual.engram --model Qwen/Qwen2.5-0.5B
```

### Inspeccionar el cartucho

```bash
tf-engram inspect ./data/manual.engram
```

### Abrir una conversación

```bash
tf-engram chat --cartridge ./data/manual.engram
```

### Ejecutar toda la suite

```bash
pytest -q
```

Resultado actual conocido: `8 passed`.

## Lo que este proyecto sí demuestra

- El modelo puede recibir memoria residual sin modificar pesos.
- Los prefijos pueden recuperar vectores desde SQLite y memmap.
- Una compuerta puede bloquear contextos normales y colisiones forzadas.
- La doble pasada corrige el bloqueo causal de atención y mejora PPL en el documento medido.
- El formato `.engram` puede separarse del Python y evolucionar hacia móviles.

## Lo que este proyecto todavía no demuestra

- No sustituye fine-tuning para razonamiento complejo.
- No garantiza precisión factual en toda pregunta posible.
- No incluye una aplicación Android completa.
- No demuestra el rendimiento óptimo con cartuchos reales de varios gigabytes.
- No demuestra que todos los modelos tengan la misma anisotropía o escala residual.

## Comparación con alternativas

| Método | Entrena pesos | Tokens extra | RAM/VRAM | Actualización | Portabilidad móvil |
|---|---|---|---|---|---|
| Fine-tuning | Sí | No | Alta | Reentrenar/adaptar | Depende del runtime |
| RAG | No | Sí | Depende del contexto | Actualizar índice | Posible |
| Ingesta contextual larga | No | Sí, consume contexto | Alta | Cambiar prompt/documento | Posible |
| **CARTUCHO-ENGRAM** | **No** | **0** | Caché limitada; disco contiene los vectores | Reconstruir el cartucho | Diseñado para SQLite + mmap |

## Informe técnico y roadmap

📄 [Informe científico completo](docs/TECHNICAL_REPORT.md)

- **v0.2.0 actual:** CLI, ingesta real, SQLite, memmap, compuerta residual.
- **v0.3.0:** API compatible con OpenAI y hot-swap de cartuchos.
- **v0.4.0:** Android nativo con Kotlin, JNI/C++, llama.cpp y lectura SQLite/mmap.

## Limitaciones científicas

Todos los números anteriores provienen de experimentos ejecutados en Apple M1 MPS. La PPL, latencia y aciertos pueden cambiar con otras arquitecturas, torch dtype, tokenizer, tamaño de chunk, umbral de filtrado o modelo base.

No se consideran cifras universales del paper. Las ecuaciones de gate y calibración de este repositorio son decisiones de ingeniería verificadas en el entorno descrito y no se presentan como especificaciones exactas tomadas sin cambios del paper original.
