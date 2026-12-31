# WiiU macOS Ventura: análisis de viabilidad

**Objetivo del proyecto:** ejecutar componentes reales de macOS 13 Ventura
(kernel XNU, kexts, dyld, launchd, y si se puede WindowServer) en una Nintendo
Wii U. La Wii U tiene una CPU PowerPC de 32 bits; Ventura solo existe para x86-64
y arm64. Este documento estudia si un traductor binario dinámico (DBT/JIT) de
x86-64 a PowerPC lo haría posible.

**Estado:** solo investigación. No hay código. Nada de lo que aquí se
describe funciona hoy, y el documento no afirma ninguna compatibilidad que no
esté demostrada. Fecha de la investigación: 2026-12-31.

**Leyenda de confianza** que se usa en todo el documento:

| Marca | Significado |
|---|---|
| **[V]** | Verificado hoy en una fuente citada (sección 10) |
| **[C]** | Conocimiento técnico establecido (manuales de IBM/Intel, código abierto de Apple o QEMU) que no se ha vuelto a comprobar para este documento |
| **[E]** | Estimación propia. Es una hipótesis que hay que medir, no un dato |
| **[?]** | Desconocido o con fuentes que se contradicen |

---

## 0. Conclusión corta

1. **Ejecución nativa: imposible.** Ventura solo se distribuye como binarios
   x86-64 y arm64. Casi todo es código cerrado: APFS, frameworks,
   WindowServer, la mayoría de los kexts. No hay nada que recompilar para
   PowerPC. **[C]**
2. **Emulación de sistema completo con un DBT (x86-64 → PPC32): concebible en
   teoría, pero no existe nada que lo haga hoy.** La herramienta obvia,
   QEMU TCG, dejó de permitir que se configure un invitado de 64 bits en un
   host de 32 bits a partir de la versión 10.0 (2025), y en la 10.2 quitó el
   backend TCG para hosts ppc32. **La última versión utilizable como base es
   la 9.2.x.** **[V]**
3. **Obstáculos graves** (sección 5):
   - una CPU de 32 bits a 1,24 GHz, sin SIMD, que tiene que emular una CPU
     de 64 bits con SSE;
   - 2 GB de RAM en total, de los que al invitado le quedarían unos
     1,2–1,4 GB **[E]**;
   - ninguna GPU que macOS pueda usar;
   - un espacio de direcciones del host de 32 bits;
   - la licencia de macOS.
4. **Meta realista: arrancar el XNU real de Ventura en modo verbose hasta
   launchd y una shell en modo monousuario (`-s`).** El escritorio
   (loginwindow + WindowServer con render por software) no se puede descartar
   en teoría, pero los cálculos de orden de magnitud dan **horas por
   arranque** y segundos por fotograma **[E]**. La sección 6 explica cómo
   sustituir esa estimación por una medida antes de escribir el DBT.
5. **El precedente más cercano es "Mac OS X PowerPC nativo", no Ventura.**
   wiiMac (abril de 2026) arranca Mac OS X 10.0 nativo en la Wii, con kernel y
   drivers parcheados. Wiintosh apunta a 10.2–10.4 en Wii y Wii U y está en
   una fase temprana. **[V]** Si lo que importa es "un Mac en la Wii U", ese es
   el camino con antecedentes. Si lo que importa es Ventura, solo queda el DBT.

---

## 1. Qué significa "ejecutar componentes reales"

Hay cuatro niveles posibles. Solo el A cumple el objetivo tal como está
planteado:

| Nivel | Qué se ejecuta de verdad | Qué hay que construir | Viabilidad |
|---|---|---|---|
| **A. Sistema completo emulado** | Todo: boot.efi, XNU x86-64, kexts, dyld, frameworks, WindowServer | DBT x86-64 → PPC32 con MMU por software, más un modelo de PC (chipset, AHCI, USB, APIC, SMC) y un firmware UEFI | Técnicamente concebible; rendimiento muy bajo (§4.5) |
| **B. Modo usuario + capa Darwin** | Binarios Mach-O x86-64 de Ventura (`/bin/ls`, `/usr/bin/*`) sobre un kernel propio | DBT de modo usuario **con MMU por software** (ver §4.2) y una reimplementación de las llamadas BSD, las trampas Mach y IOKit (estilo Darling) | Ejecuta componentes reales, pero no "macOS": no hay XNU, ni kexts, ni GUI real |
| **C. Portar XNU de Ventura a PPC32** | Solo las partes de código abierto del kernel | Volver a escribir `osfmk` para PPC32, que dejó de existir con Snow Leopard, y adaptar un kernel solo-LP64 a una CPU de 32 bits | Sin valor: los kexts (APFS incluido) y todo el userland siguen siendo x86-64 cerrado |
| **D. Mac OS X PowerPC nativo** | Mac OS X 10.x real, nativo | Bootloader y drivers propios (como wiiMac/Wiintosh) | Hay antecedentes (10.0 en Wii). No es Ventura |

El resto del documento analiza el nivel **A** y usa B, C y D como
comparación.

---

## 2. El hardware: Wii U

| Componente | Datos | Confianza |
|---|---|---|
| CPU "Espresso" | 3 núcleos derivados del PowerPC 750CL, ~1,243 GHz. Cifras obtenidas por ingeniería inversa (marcan, fail0verflow), nunca confirmadas por Nintendo ni IBM | [V] |
| L2 | Núcleo 0: 512 KB · **núcleo 1: 2 MB** · núcleo 2: 512 KB | [V] |
| Coherencia | fail0verflow: subsistema L2 y bus rediseñados, coherencia entre núcleos | [V] |
| ISA | PowerPC de **32 bits**: 32 GPR de 32 bits, 32 FPR de 64 bits, *paired singles* (2×float32) heredados de Gekko/Broadway, **sin AltiVec/VMX**, **sin instrucciones enteras de 64 bits** | [C] |
| Endianness | Big-endian. Cargas y almacenamientos con inversión de bytes: `lwbrx`/`stwbrx` (32 bits) y `lhbrx`/`sthbrx` (16 bits). **No existe** la versión de 64 bits ni una carga FP con inversión de bytes | [C] |
| Atómicas | `lwarx`/`stwcx.` de **32 bits** únicamente | [C] |
| FPU | IEEE-754 double en hardware. **El 750 no implementa `fsqrt`**; solo la estimación `frsqrte` | [C] |
| Barreras | `sync`, `eieio`, `isync`. `lwsync` es un `sync` con L=1, y los núcleos anteriores a esa instrucción lo ejecutan como `sync` completo | [C] |
| MMU | Direcciones efectivas de 32 bits, 16 registros de segmento de 256 MB, tabla de páginas con hash (recorrido por hardware), BAT, páginas de 4 KB | [C] |
| Caché | Líneas de 32 bytes. El código generado necesita `dcbst`+`sync`+`icbi`+`isync` | [C] |
| RAM | MEM1: 32 MB de eDRAM en la GPU · MEM2: **2 GB** de DDR3 que empiezan en 256 MiB. Linux activa HIGHMEM para llegar a los 2 GB | [V] |
| GPU "Latte" | SoC a medida derivado de la familia R7xx de AMD (TeraScale), sin equivalente directo en ningún R7xx comercial. eDRAM MEM1 de 32 MB, además de MEM0 (2 MB) y ~1 MB de SRAM | [V] (análisis de la comunidad) |
| Procesador de seguridad | "Starbuck", un ARM9 integrado en Latte que ejecuta IOSU | [V] |
| E/S | SD, 4 puertos USB 2.0, eMMC interna cifrada por consola, Wi-Fi, HDMI, GamePad por un enlace inalámbrico propio | [C] |

### Linux en la Wii U (el host propuesto)

| Aspecto | Estado | Confianza |
|---|---|---|
| Kernel | linux-wiiu: una rama propia de Linux 6.6 mantenida por Ash Logan (2025). El intento de integrarla en mainline (2022) no consta como completado | [V] |
| SMP | El RFC de 2022 lo daba como no soportado. t2linux (sin fecha) dice que Linux usa un solo núcleo por problemas de coherencia. En 2025 se cita un repositorio aparte de parches SMP cuyo estado no consta | [?] |
| Framebuffer | Funciona: es un framebuffer plano que linux-loader deja configurado | [V] |
| GPU | Sin driver | [V] |
| Wi-Fi | No funciona | [V] |
| USB / SD / SATA | El RFC habla de "la mayor parte del hardware básico". Hay un binding AHCI de Latte. No he encontrado confirmación explícita de USB | [?] |
| Arranque | linux-loader (`fw.img` en la SD) a través de un exploit de IOSU; el kernel `dtbImage.wiiu` se lee de la SD. También existen NPLL (Wii-Linux) e ISFShax + minute (boot1) | [V] |

**Consecuencia:** antes de diseñar el DBT hay que confirmar en la consola
real que funcionan el USB (disco y teclado/ratón), la SD y, si es posible,
los 3 núcleos. Si solo funciona un núcleo, la arquitectura pierde el
paralelismo de la §6.

---

## 3. Qué necesita macOS 13 Ventura (versión Intel)

| Requisito | Detalle | Confianza |
|---|---|---|
| ISA de usuario | Gran parte del userland necesita **AVX2**: en Intel se instala solo la caché compartida de dyld `x86_64h` (Haswell o posterior) | [V] |
| Caché sin AVX2 | Ventura incluye otra caché x86_64 sin AVX2, pensada para Rosetta en Apple Silicon. **CryptexFixup** (Dortania) la instala en Intel. Inconvenientes conocidos: las actualizaciones delta dejan de funcionar, y Apple podría quitarla | [V] |
| Base exacta de esa caché | Rosetta, en la época de Ventura, no traducía AVX (Apple cambió la documentación después). Por eso se espera SSE4.2 como techo, pero **no está comprobado** | [?] → tarea R2 (§8) |
| Firmware | UEFI x86-64. `boot.efi` es cerrado. OpenCore (abierto) monta SMBIOS, ACPI y NVRAM y permite falsear CPUID. OSX-KVM usa OVMF + OpenCore | [V] |
| SMC | macOS comprueba la clave OSK del AppleSMC. QEMU la emula con `isa-applesmc,osk=…`; la clave hay que sacarla de un Mac propio y no se publica aquí | [V] |
| Kernel | xnu-8792 (13.0–13.2.1), publicado en `apple-oss-distributions/xnu`. Solo contiene x86_64 y arm64; desde 10.8 es solo de 64 bits (LP64) | [V] / [C] |
| Kexts | Se cargan desde *kernel collections* (BootKernelExtensions.kc, etc.). Son binarios x86-64, la mayoría cerrados. **APFS es cerrado**, y el volumen de sistema de Ventura es APFS sellado (SSV) | [C] |
| RAM | Apple no publica un mínimo para Ventura. En VMs lo habitual son 4–8 GB | [?] / [E] |
| Disco | Decenas de GB, más el espacio libre que pide el instalador | [C] |
| GPU | Para arrancar no hace falta Metal. Las VMs sin aceleración arrancan con un framebuffer sin aceleración y composición por software, que es lenta. Las apps que exigen Metal no funcionan | [C] |
| Virtualización conocida | OSX-KVM asume VT-x/AMD-V **y AVX2** para Ventura. No he encontrado ningún informe de Ventura x86 arrancando **solo con TCG**, sin KVM | [V] / [?] |

---

## 4. Análisis por área

### 4.1 Kernel XNU

- **No sirve portar XNU.** El código PowerPC (`osfmk/ppc`) existe hasta la
  rama de 10.5 (xnu-1228). Snow Leopard ya fue solo Intel **[V]**, y el XNU
  de Ventura no conserva nada de esa parte. Aunque se portara xnu-8792 a
  PPC32, el resultado sería un kernel Darwin sin APFS, sin kexts de Apple y sin
  userland. Eso es PureDarwin, no macOS (nivel C).
- **En el nivel A, XNU no se modifica.** Se ejecuta el binario real de
  Ventura, y el DBT debe imitar lo que XNU espera de un Mac Intel:
  - modo largo, paginación de 4 niveles;
  - `SYSCALL`/`SYSRET` y `SWAPGS`;
  - LAPIC (con temporizador TSC-deadline) e IOAPIC/MSI;
  - HPET y un TSC monótono;
  - las MSR que consulta, y un CPUID con familia y modelo aceptables;
  - NX y excepciones precisas.
  OpenCore ya resuelve muchas de estas diferencias en hackintosh y en VMs
  **[C]**.
- **Argumentos de arranque útiles** (todos existen en XNU **[C]**):
  - `-v`: verbose;
  - `-s`: monousuario;
  - `cpus=1`: un solo vCPU;
  - `debug=…`: para obtener información de los kernel panics.
- **Tiempos de espera:** con un invitado entre cientos y miles de veces más
  lento, saltarán los watchdogs y los tiempos de espera de launchd e IOKit.
  La mitigación es el **tiempo virtual ligado a instrucciones** (`icount` en
  QEMU): el invitado ve una máquina coherente aunque lenta. A cambio,
  `icount` exige TCG de un solo hilo **[C]**.

### 4.2 ABI y modelo de datos

- **Sistema completo (A):** la ABI del invitado da igual, porque se emula la
  CPU y la ABI de Darwin x86-64 (SysV) se conserva bit a bit. La ABI del host
  (PPC32 SysV) solo afecta a las llamadas del JIT a sus *helpers*.
- **Modo usuario (B):** aquí la ABI lo es todo. Las llamadas al sistema de
  Darwin x86-64 entran por `syscall` con la clase en `rax` (0x2000000 BSD,
  0x1000000 Mach) **[C]**. Hay que reimplementar Mach (puertos, mensajes),
  BSD, la commpage (`0x00007fffffe00000` **[C]**) y los user clients de
  IOKit. Darling lo hace, pero solo en hosts x86-64.
- **LP64 en un host ILP32: el obstáculo estructural.** Las direcciones del
  invitado tienen 48 bits:
  - el `__PAGEZERO` de los Mach-O x86-64 ocupa los primeros 4 GB;
  - la caché compartida y la pila del invitado están en la parte alta del
    espacio de 47 bits;
  - el kernel está en la mitad superior.
  Nada de eso cabe en las direcciones de 32 bits del host. **Incluso en modo
  usuario (B) hace falta una MMU por software**: no vale el truco de
  `guest_base` que usan qemu-user, box64 o FEX en hosts de 64 bits.
- **Sin *thunking* nativo.** Box64 y Rosetta ganan mucha velocidad llamando
  a bibliotecas nativas del host. Aquí los punteros del invitado (64 bits) y
  los del host (32 bits) no se pueden mezclar, y todo pasaría por
  serialización. Además, las bibliotecas de Apple no tienen equivalente para
  PPC. Esa vía de optimización queda fuera.

### 4.3 Memoria

**Espacio de direcciones del host:** Linux PPC32 con reparto 3G/1G deja unos
3 GB virtuales por proceso **[C]**. La RAM física son 2 GB, con HIGHMEM
**[V]**.

**Presupuesto de RAM [E]:**

| Consumidor | Estimación |
|---|---|
| Kernel Linux + userland mínimo, sin X11 | 80–150 MB |
| Caché de código del DBT y sus metadatos | 128–300 MB |
| Modelo de dispositivos y VRAM emulada (1920×1080×4 ≈ 8 MB por buffer) | 20–60 MB |
| **RAM del invitado (lo que queda)** | **≈ 1,2–1,4 GB** |

Ventura con unos 1,3 GB: no he encontrado datos **[?]**. Mi expectativa
**[E]** es que el modo monousuario cabe, y que una sesión gráfica se ahogaría
en el compresor de memoria (WKdm, que además gasta CPU emulada) y en el swap
del invitado sobre USB 2.0.

**MMU del invitado:**
- Paginación x86 de 4 niveles, recorrida por software.
- Una TLB por software (como `softmmu` de QEMU), consultada en cada acceso a
  memoria.
- RAM física del invitado en un único `mmap` contiguo. MMIO despachado por
  rangos.
- **Formato en memoria:** la RAM del invitado se guarda little-endian, tal
  cual, para que el DMA emulado y los dispositivos la vean bien. Cada acceso
  usa `lwbrx`/`stwbrx`, y un acceso de 64 bits son dos de 32. Las cargas de
  `double` pasan por GPR → pila → `lfd`, porque no hay `lfdbrx`.
- **Idea por investigar [?]:** se podría usar la MMU del host
  (segmentos de 256 MB) como caché de ventanas del espacio del invitado,
  para saltarse la TLB por software en el camino rápido. Desde un proceso
  Linux no es viable. Haría falta un DBT bare-metal o un módulo del kernel,
  y eso implica perder o duplicar los drivers de linux-wiiu.
- **MEM1 (32 MB de eDRAM):** podría alojar estructuras muy usadas (TLB por
  software, la parte caliente de la caché de código), si su latencia desde la
  CPU es mejor que la de MEM2. **[?]** Hay que medirlo (tarea R4).

**Modelo de memoria (TSO frente a PowerPC):**
- x86 garantiza todo el orden salvo almacenamiento → carga. PowerPC es débil.
- Con varios vCPU en paralelo (MTTCG), cada acceso del invitado necesita
  `lwsync`, que en el 750 equivale a un `sync` completo **[C]**. El coste
  sería prohibitivo.
- **Pregunta abierta [?]:** el 750 emite las cargas y los almacenamientos en
  orden. Es posible que Espresso se comporte en la práctica de forma más
  fuerte de lo que exige la arquitectura. Solo lo dirían pruebas *litmus*
  en el hardware (tarea R3), y aun así sería una apuesta, no una garantía.
- **Atómicas:** `LOCK CMPXCHG` de 64 bits y `CMPXCHG16B` no tienen
  equivalente sobre `lwarx`/`stwcx.` de 32 bits. Con varios vCPU haría falta
  ejecución exclusiva (parar los demás vCPU), y eso serializa todo.
  **Recomendación:** un solo vCPU (`cpus=1`), con TCG de un hilo. Así las
  atómicas son triviales y `icount` es posible.

### 4.4 CPU: diseño del traductor x86-64 → PPC750

Este es el núcleo del proyecto. Puntos de diseño y su coste:

**Decodificación.** Prefijos, REX, ModRM/SIB, direccionamiento relativo a
RIP, más:
- x87;
- MMX/SSE…SSE4.2 (y AVX/AVX2 si no se usa CryptexFixup);
- todas las instrucciones de sistema: `MOV CRn`, `LGDT`/`LIDT`, `INVLPG`,
  `WRMSR`, `CPUID`, `RDTSC(P)`, `SYSCALL`, `IRETQ`, `XSAVE`…

El frontend i386/x86_64 de QEMU tiene decenas de miles de líneas **[C]**.
Volver a escribirlo es trabajo de años-persona.

**Registros.**
- El invitado tiene 16 registros de 64 bits, que equivalen a 32 registros de
  32 bits, más RIP y las flags.
- El host tiene unos 27 GPR utilizables, porque `r1` es la pila, `r2` el TLS
  en Linux ppc32 y `r0` tiene una semántica especial en el direccionamiento.
- Propuesta: fijar `env` y la base de la TLB por software en registros, y
  cachear dentro de cada bloque las mitades bajas de los registros más
  usados (RSP, RAX, RDI, RSI…).

**Aritmética de 64 bits con registros de 32.** `addc`/`adde`, `subfc`/`subfe`,
`mulhwu` (para `MUL` 64×64 hacen falta unas 4 multiplicaciones), y divisiones
de 64 bits mediante un *helper*.

Optimización clave **[E]**: seguir el estado de la **mitad alta**. En x86-64,
toda operación de 32 bits pone a cero los 32 bits altos, de modo que el DBT
sabe a menudo que la mitad alta es 0, una extensión de signo o una constante
(como en los punteros de kernel `0xffffff80…`). En esos casos emite una sola
operación de 32 bits.

**Flags (EFLAGS).**
- Evaluación perezosa: guardar la operación y sus operandos, y calcular CF,
  ZF y el resto solo cuando se lean.
- Fusionar `cmp`/`test` + `jcc` en `cmpw`/`cmplw` del host. Una comparación
  de 64 bits se hace con la mitad alta y, si son iguales, la mitad baja sin
  signo.
- Análisis de vida de las flags por bloque: la mayoría se escriben y nunca
  se leen.

**Accesos a memoria por la TLB por software** **[E]**, unas 15–25
instrucciones del host en el camino rápido:
- calcular la dirección de 64 bits;
- obtener el índice de la TLB;
- comparar la etiqueta de 64 bits (dos comparaciones);
- sumar el desplazamiento;
- uno o dos `lwbrx`.

En x86 alrededor de un tercio de las instrucciones tocan memoria. Esto domina
el coste.

**Saltos.**
- Encadenamiento directo de bloques. `b` llega a ±32 MB, así que la caché de
  código debe medir ≤ 32 MB por región o usar trampolines **[C]**.
- Los saltos indirectos (`ret`, `call [reg]`, tablas de dispatch de
  Objective-C) pasan por una tabla hash. Una pila de retorno en la sombra
  abarata los `ret`.

**Coma flotante.**
- **SSE escalar double:** el hardware sirve para `add`/`sub`/`mul`/`div`
  si se traducen los modos de redondeo de MXCSR a FPSCR. Hay que corregir a
  mano dos cosas: la propagación de NaN y el NaN por defecto (en x86 es el
  "indefinido" negativo `0xFFF8…`, en PowerPC es positivo). `sqrtsd` no tiene
  `fsqrt` en el 750, así que necesita softfloat o Newton-Raphson con
  redondeo correcto.
- **DAZ/FTZ:** el modo no IEEE de FPSCR (NI) no tiene la misma semántica;
  hay que resolverlo por software.
- **x87 de 80 bits:** softfloat. macOS lo usa poco (`long double` en libm),
  pero lo usa.
- ***Paired singles*:** podrían hacer dos operaciones float32 por
  instrucción para `*ps`. Hay que comprobar antes que su redondeo y sus
  denormales son IEEE exactos. **[?]** La documentación de emuladores de
  Wii U como Cemu puede servir de referencia.

**SIMD entero (SSE2–SSE4.2).** Todo escalar: entre 4 y 16 operaciones del host
por instrucción, o *helpers* para `pshufb`, `pcmpistri` y similares. Las
funciones de cadenas y memoria de libc y libplatform los usan mucho **[E]**.

**Macroinstrucciones nativas: una idea a favor [E].** Si el CPUID emulado
anuncia AES-NI, CRC32 (SSE4.2) o PCLMULQDQ, se pueden implementar como
*helpers* nativos en PPC. corecrypto y las rutinas de compresión del invitado
pasan entonces por código nativo, en lugar de por implementaciones por
software emuladas instrucción a instrucción. Lo mismo vale para `REP MOVS` y
`REP STOS`: hacerlas como copias masivas nativas, con la inversión de bytes
resuelta por bloques.

**Código automodificable.** Las páginas que contienen código traducido se
marcan en la TLB por software, y una escritura invalida sus traducciones. Al
generar código, el host tiene que ejecutar `dcbst`/`sync`/`icbi`/`isync` por
cada línea de 32 bytes. Los JIT del invitado (JavaScriptCore) provocarían
retraducciones continuas.

**Excepciones precisas.** Un fallo de página a mitad de instrucción
(`REP MOVS`, `PUSH [mem]`, `CMPXCHG`) debe dejar el estado x86 exacto. Hace
falta poder reconstruir RIP y las flags desde cualquier punto de un bloque,
como hace el `restore_state_to_opc` de QEMU **[C]**.

**Uso de los 3 núcleos [E]** (si linux-wiiu tiene SMP):
- **núcleo 1 (2 MB de L2):** el hilo del vCPU, que es el que más se
  beneficia de la caché;
- otro núcleo: una segunda fase de compilación que reoptimiza en segundo
  plano los bloques calientes;
- el tercero: E/S, display y USB.

Con un solo núcleo todo esto se reduce a intercalar tareas en un hilo.

### 4.5 Rendimiento esperado [E]

**Todo lo de esta sección son estimaciones de orden de magnitud. La §6
(fase F1) explica cómo medirlas.**

| Clase de instrucción del invitado | Instrucciones del host por cada una [E] |
|---|---|
| ALU de 32 bits (mitad alta conocida) | 3–8 |
| ALU de 64 bits registro-registro | 6–14 |
| Carga/almacenamiento (camino rápido de la TLB) | 15–25 |
| `cmp` + `jcc` fusionados / con flags perezosas | 4–10 / 15–30 |
| Salto indirecto, `ret` | 20–40 |
| SSE escalar double (hardware / softfloat) | 10–30 / 50–200 |
| SSE entero de 128 bits | 20–100 |
| x87 | 100–500 |
| Excepción, interrupción, cambio de CR3 | miles |

- Host: un 750 a 1,24 GHz, con un IPC de ~0,6–0,9 en código JIT lleno de
  saltos y cargas → unos 0,75–1,1 G instrucciones/s por núcleo.
- Con una media de 20–40 instrucciones del host por instrucción del
  invitado: **20–60 M instrucciones x86-64 por segundo**.
- Un núcleo x86 actual ejecuta unos 10 G/s. **El invitado sería entre
  ~150 y ~500 veces más lento que un solo núcleo moderno.**

**Arranque.** No se sabe cuántas instrucciones ejecuta Ventura para arrancar
**[?]**. Por ejemplo:

| Instrucciones hasta la shell o el escritorio | A 60 M/s | A 20 M/s |
|---|---|---|
| 2×10¹¹ | ~0,9 h | ~2,8 h |
| 10¹² | ~4,6 h | ~14 h |

Hay que sumar la E/S por USB 2.0 (~30–40 MB/s en el mejor caso **[C]**).

**Escritorio.** La composición de WindowServer sin GPU es SSE en el invitado
sobre millones de píxeles por fotograma: entre segundos y decenas de segundos
por fotograma **[E]**.

### 4.6 GPU y salida de vídeo

- **Latte no se puede usar desde macOS.** Ventura no tiene ningún driver
  TeraScale: Metal en AMD exige GCN o posterior **[C]**. Además, Latte no es
  un dispositivo PCI que se pueda pasar al invitado, y sus drivers serían
  x86 de todos modos. Dortania señala que en Ventura sin AVX2 ni siquiera las
  Polaris funcionan **[V]**.
- **Lo viable:** que el invitado vea un framebuffer simple (GOP de OVMF o un
  `ramfb`/VGA estándar emulado) y use el modo sin aceleración que se ve en las
  VMs.
- **En el host:** copiar los rectángulos modificados del framebuffer del
  invitado (BGRA little-endian) al framebuffer plano que deja linux-loader
  **[V]**, convirtiendo formato y orden de bytes. El ancho de banda es
  modesto (1280×720×4 ≈ 3,7 MB por fotograma completo) si solo se copian
  las zonas modificadas.
- **Opcional:** un driver mínimo del procesador de comandos de Latte para
  usarlo como *blitter* y escalador. Las especificaciones públicas de AMD
  para R6xx/R7xx y el driver r600 de Mesa son puntos de partida, aunque Latte
  no es un R7xx comercial **[?]**. No acelera macOS; solo descarga a la CPU
  de la copia.
- **GamePad:** su pantalla usa un enlace inalámbrico con vídeo comprimido.
  No conozco soporte en Linux **[?]**. Salida prevista: solo la TV (HDMI).

### 4.7 Drivers

**Dentro del invitado:** se emula hardware para el que Ventura ya trae kexts.
No se escribe ningún kext.

| Dispositivo emulado | Kext de Ventura | Confianza |
|---|---|---|
| Chipset Q35/ICH9 + ACPI (OVMF/OpenCore) | AppleACPIPlatform y familia | [C] (lo usa OSX-KVM) |
| AHCI (ICH9) | AppleAHCIPort | [C] |
| xHCI + teclado/tablet USB HID | AppleUSBXHCI, IOHIDFamily | [C] (macOS no tiene driver PS/2 propio) |
| `isa-applesmc` | AppleSMC | [V] |
| Red: vmxnet3 / e1000-82545em / virtio | Hay informes que se contradicen | [?] (opcional al principio) |
| Audio HDA | AppleHDA necesita un codec y layout reconocidos | [?] (fuera del alcance inicial) |
| Framebuffer GOP | Sin kext específico (modo sin aceleración) | [C] |

**En el host (linux-wiiu):** hace falta USB (disco del invitado, teclado y
ratón), SD (arranque) y el framebuffer (salida). Solo el framebuffer está
confirmado **[V]**. El USB es el primer punto a verificar (tarea R1).

### 4.8 Bootloader y cadena de arranque

```
 Wii U encendida
   │
   ├─ boot0 (ROM de Starbuck) → boot1 ............................. [Nintendo]
   │     └─ (opcional) ISFShax + minute: control desde boot1 ...... existe [V]  ⚠ riesgo de brick
   ├─ IOSU exploit + linux-loader (fw.img en la SD) ............... existe [V]
   │     o NPLL (cargador universal de Wii-Linux) ................. existe [V]
   ├─ Linux linux-wiiu 6.6, PPC32 (dtbImage.wiiu) ................. existe [V]
   ├─ Userland PPC32 compatible con G3 (sin AltiVec) .............. comprobar distribución [?]
   │
   ├─ Emulador DBT (proceso de usuario) ........................... HAY QUE CONSTRUIRLO
   │     └─ vector de reset x86 emulado
   ├─ OVMF (UEFI x86-64) ........................................... existe (x86); se ejecuta emulado
   ├─ OpenCore (BOOTx64.efi): SMBIOS, ACPI, CPUID falso,
   │   CryptexFixup, SecureBootModel=Disabled ...................... existe [V]; config propia
   ├─ boot.efi de Apple (en el volumen Preboot, x86-64, cerrado) .. real, emulado
   ├─ BootKernelExtensions.kc → XNU xnu-8792 x86-64 ............... real, emulado
   ├─ launchd → modo monousuario (-s) ............................. META REALISTA
   └─ loginwindow / WindowServer (render por software) ........... meta ambiciosa [E: horas]
```

**ISFShax no hace falta.** El camino de linux-loader o NPLL basta para el
host, y los guías avisan de que un superbloque mal instalado deja la consola
inservible **[V]**.

### 4.9 Almacenamiento

- La eMMC interna está cifrada por consola, la usa Cafe OS y tiene a lo sumo
  32 GB **[C]**. **No se toca.**
- El disco del invitado va en un disco USB externo: una imagen en bruto o
  qcow2 con APFS dentro, creada con el instalador. **La instalación de
  Ventura conviene hacerla en un PC** (QEMU/KVM, OSX-KVM), con el mismo
  modelo de máquina y la misma configuración de OpenCore. La Wii U solo
  arranca la imagen ya instalada. Instalar en la Wii U llevaría días **[E]**.
- La caché de bloques del host compite por la misma RAM que el invitado.

### 4.10 Licencia y aspectos legales

- La licencia de macOS permite instalarlo y usarlo en un ordenador de marca
  Apple **[V]** (paráfrasis de terceros; verificar en
  `apple.com/legal/sla` el texto exacto de macOS 13). **Ejecutar Ventura en
  una Wii U incumple esa condición.**
- Para que esto siga siendo investigación personal:
  - no se distribuyen imágenes de macOS, kernel collections, `boot.efi` ni la
    clave OSK del SMC;
  - cada persona usa su propia copia, obtenida legalmente, y extrae la clave
    de su propio Mac;
  - el repositorio solo contiene código propio, documentación y
    configuraciones.
- La Wii U necesita un exploit para ejecutar código propio. Eso tiene sus
  propias implicaciones (garantía, servicios en línea). ISFShax además puede
  dejar la consola inservible.

---

## 5. Resumen de obstáculos

| # | Obstáculo | Severidad | Mitigación | Riesgo residual |
|---|---|---|---|---|
| O1 | Ventura solo existe para x86-64/arm64 y es casi todo cerrado | Bloqueante para lo nativo | DBT de sistema completo (nivel A) | — |
| O2 | QEMU no configura x86-64 en hosts de 32 bits desde 10.0, y quitó el backend ppc32 en 10.2 | Grave | Fork de QEMU 9.2.x como base congelada | Hay que mantener el fork; sin correcciones de upstream |
| O3 | Invitado de 64 bits en una CPU de 32 bits sin SIMD | Grave | Seguimiento de la mitad alta, flags perezosas, *helpers* nativos | Rendimiento ~150–500× más lento que un núcleo moderno [E] |
| O4 | Espacio de direcciones del host de 32 bits: no hay mapeo directo del invitado | Grave | TLB por software en todos los accesos | Coste por acceso [E: 15–25 instrucciones] |
| O5 | RAM: invitado de ≤ ~1,3 GB | Grave | Modo monousuario, nada de GUI al principio, swap del invitado en USB | La sesión gráfica puede ser inviable [E] |
| O6 | Userland con AVX2 | Moderado | CryptexFixup (caché sin AVX2), o emular AVX2 | Base ISA exacta sin verificar [?]; Apple podría quitar la caché |
| O7 | Big-endian frente a little-endian | Moderado | `lwbrx`/`stwbrx`; 64 bits = 2×32; FP vía GPR | Coste fijo por acceso |
| O8 | TSO frente al modelo débil; atómicas de 64 y 128 bits | Moderado (con 1 vCPU) / Grave (con MTTCG) | 1 vCPU, TCG de un hilo | Sin paralelismo del invitado |
| O9 | Watchdogs y tiempos de espera del invitado | Grave | `icount` (tiempo virtual ligado a instrucciones) | Incompatible con MTTCG; tiempos de USB HID [?] |
| O10 | Sin GPU utilizable | Grave para la GUI | Framebuffer sin aceleración + copia al framebuffer del host | Composición por software lentísima [E] |
| O11 | Estado de linux-wiiu: SMP, USB | Grave si falta el USB | Verificar primero (R1) | Si no hay USB, no hay disco ni teclado |
| O12 | Sin `fsqrt`; NaN y DAZ/FTZ distintos | Menor | softfloat y correcciones a mano | Coste en código FP |
| O13 | Licencia de macOS | No técnico | Solo investigación personal; no distribuir nada de Apple | El incumplimiento sigue ahí |

---

## 6. Arquitectura experimental propuesta

```
┌──────────────────────────── Nintendo Wii U ─────────────────────────────┐
│  Espresso (PPC750 ×3)                         Latte (GPU, Starbuck, E/S) │
│ ┌──────────────────────────────────────────────────────────────────────┐ │
│ │ Linux linux-wiiu 6.6 (PPC32) · fbdev · USB · SD                      │ │
│ │ ┌──────────────────────── wiiu-ventura-dbt ────────────────────────┐ │ │
│ │ │  vCPU x86-64 (1 hilo, núcleo 1 / 2 MB L2)                        │ │ │
│ │ │   decodificador x86-64 → IR por bloque → optimizaciones:         │ │ │
│ │ │   mitad alta conocida · vida de flags · cmp+jcc · encadenamiento │ │ │
│ │ │   → backend PPC750 → caché de código (≤32 MB por región)         │ │ │
│ │ │  TLB por software · RAM del invitado LE (~1,3 GB, mmap) · icount │ │ │
│ │ │  helpers nativos: AES-NI, CRC32, PCLMUL, REP MOVS/STOS, softfloat│ │ │
│ │ │  ────────────────────────────────────────────────────────────── │ │ │
│ │ │  Modelo de máquina Q35: LAPIC/IOAPIC/HPET, AHCI, xHCI+HID,       │ │ │
│ │ │  isa-applesmc, framebuffer simple, NVRAM                         │ │ │
│ │ │  Backends: disco USB (raw/qcow2) · teclado/ratón USB ·           │ │ │
│ │ │            framebuffer → fbdev (BGRA-LE → formato Latte)         │ │ │
│ │ └──────────────────────────────────────────────────────────────────┘ │ │
│ └──────────────────────────────────────────────────────────────────────┘ │
└──────────────────────────────────────────────────────────────────────────┘
   Invitado: OVMF → OpenCore → boot.efi → XNU 13.x → launchd → (-s) shell
```

### 6.1 Decisión: fork de QEMU 9.2, no un DBT desde cero

- Un DBT nuevo implica volver a escribir el frontend x86-64 completo, más el
  modelo de PC: años-persona antes de ver una línea de XNU. QEMU 9.2 ya trae
  un frontend x86-64 completo (con AVX2 en TCG desde 7.2 **[C]**), un backend
  TCG para PPC32 (hasta 10.1) y todos los dispositivos que usa OSX-KVM.
- **Línea base:** cruzar QEMU 9.2.x para `powerpc-linux-gnu` con el CPU 750
  como objetivo (sin AltiVec) y medir.
- **El "DBT propio"** pasa a ser una serie de cambios en ese fork, cada uno
  medido contra la línea base. Dos tipos:
  - en el backend `tcg/ppc` y en `target/i386`: seguimiento de la mitad
    alta, fusión `cmp`+`jcc`, camino rápido de la TLB ajustado al 750;
  - *helpers* nativos y la segunda fase de compilación en otro núcleo.
- **Si el fork se queda corto**, se extraen las piezas medidas a un motor
  propio. El diseño de la §4.4 sirve también para ese caso.

### 6.2 Fases y criterios de salida

| Fase | Qué | Criterio de salida | Qué se mide |
|---|---|---|---|
| **F0** | Host: linux-wiiu en la consola | USB (disco + HID) y SD funcionan; se sabe cuántos núcleos usa Linux | CoreMark por núcleo; ancho de banda de MEM2 y MEM1; coste de `sync`, `lwbrx`, `icbi` |
| **F1** | Perfil en un PC (sin Wii U) | Ventura arranca en QEMU **TCG sin KVM** en x86-64, con la configuración final (1 vCPU, CPU sin AVX2 + CryptexFixup) | **Instrucciones totales del invitado** hasta `-s` y hasta loginwindow (plugin `insn` de TCG, que funciona en un host de 64 bits); mezcla de instrucciones. Esto sustituye las estimaciones de la §4.5 |
| **F2** | QEMU 9.2 cruzado, en la Wii U | Arranca un kernel Linux x86-64 mínimo + busybox, y los tests de kvm-unit-tests x86_64 pasan | MIPS del invitado → con F1 da el tiempo de arranque real previsto |
| **F3** | Firmware | OVMF llega a la shell UEFI; OpenCore muestra el selector | Tiempo; fallos de CPUID y MSR |
| **F4** | Arranque de Apple | `boot.efi` carga la kernel collection; XNU imprime en verbose | Primer panic o bloqueo |
| **F5** | **Meta realista** | `-v -s cpus=1`: aparece `sh-3.2#` (el XNU, launchd y userland reales de Ventura) | Tiempo total; RAM del invitado usada |
| **F6** | Ambiciosa | Arranque multiusuario, loginwindow, WindowServer por software | Segundos por fotograma |
| **Opt** | Optimización (desde F2) | Cada cambio del fork reduce las instrucciones del host por instrucción del invitado sin romper F2–F5 | Instrucciones del host por instrucción del invitado, por clase |

**F1 es la fase que más reduce la incertidumbre por menos dinero.** Antes de
tocar la Wii U se obtiene el número de instrucciones x86-64 que cuesta llegar
a cada hito. Junto con los MIPS de F2, da el tiempo real que costaría en la
Wii U. Si sale, por ejemplo, de "días hasta la shell", el proyecto se replantea
antes de invertir en el DBT.

---

## 7. Alternativas evaluadas

| Alternativa | Por qué no es la principal |
|---|---|
| Portar XNU de Ventura a PPC32 (nivel C) | Sin APFS, kexts ni userland: no es macOS |
| Modo usuario + capa Darwin (nivel B) | Necesita MMU por software igualmente (§4.2) y reimplementar Mach/BSD/IOKit; no ejecuta XNU ni la GUI real. Puede ser un subproyecto para binarios de línea de comandos |
| Box64 / FEX / Rosetta 2 | Solo hosts de 64 bits (ARM64, x86-64, RISC-V…); Rosetta solo existe en Apple Silicon. Ninguno tiene backend para PPC32 |
| QEMU ≥ 10.0 | No configura x86-64 en hosts de 32 bits [V] |
| DBT bare-metal, sin Linux | Control total de la MMU (segmentos) a cambio de volver a escribir los drivers de USB, SD y vídeo. Solo merece la pena si F2 demuestra que la TLB por software es el cuello de botella y Linux impide la alternativa |
| Mac OS X PPC nativo (nivel D) | Es el camino con precedentes (wiiMac, Wiintosh), pero el objetivo es Ventura. Recomendable como proyecto paralelo si interesa "un Mac en la Wii U" |
| Usar Latte o Starbuck para traducir | Latte no tiene un modelo de cómputo general documentado ni driver en Linux; Starbuck es un ARM9 lento para E/S. No ayudan al DBT |

---

## 8. Tareas de investigación abiertas

| ID | Pregunta | Cómo resolverla |
|---|---|---|
| R1 | ¿Funcionan USB, SD y SMP en linux-wiiu 6.6 hoy? | Arrancar en la consola; revisar el GitLab de linux-wiiu y el repositorio de parches SMP |
| R2 | ¿Qué ISA usa exactamente la caché de dyld sin AVX2 de Ventura (¿SSE4.2? ¿POPCNT? ¿AES-NI?)? | Extraerla (dyld-shared-cache-extractor) y desensamblarla contando las extensiones usadas |
| R3 | ¿Es Espresso en la práctica más fuerte que el modelo de memoria de PowerPC? | Pruebas *litmus* (MP, SB, LB, IRIW) en los 3 núcleos, si hay SMP |
| R4 | Latencia y ancho de banda de MEM1 frente a MEM2 desde la CPU | Microbenchmarks en F0 |
| R5 | ¿Arranca Ventura con ~1,3 GB de RAM? | En el PC (F1), bajando `-m` |
| R6 | ¿Son *paired singles* IEEE exactos para `*ps` de SSE? | Comparación exhaustiva o aleatoria contra softfloat en la consola |
| R7 | ¿Qué distribución PPC32 ofrece un userland compatible con G3 (sin AltiVec) y un toolchain reciente? | Probar Adélie, ArchPOWER y Gentoo ppc en F0 |
| R8 | ¿Qué red y qué audio reconoce Ventura x86 en QEMU? | Probar en el PC (F1) |
| R9 | ¿Instrucciones x86-64 hasta `-s` y hasta loginwindow? | F1 |

---

## 9. Qué no promete este documento

- No afirma que Ventura arranque en una Wii U. Ningún proyecto lo ha
  demostrado, y no he encontrado ni siquiera un informe de Ventura x86
  arrancando solo con TCG en un PC.
- Las cifras marcadas con [E] son hipótesis para planificar. Sustituirlas por
  medidas es el objetivo de F0–F2.
- No incluye ni incluirá binarios, imágenes ni claves de Apple.

---

## 10. Fuentes

Hardware de la Wii U y Linux:
- [Espresso (processor) – Wikipedia](https://en.wikipedia.org/wiki/Espresso_(processor))
- [fail0verflow – Console Hacking 2013: Omake](https://fail0verflow.com/blog/2014/console-hacking-2013-omake/)
- [Copetti – Wii U Architecture](https://classic.copetti.org/writings/consoles/wiiu)
- [AnandTech – Nintendo Wii U Teardown](https://m.anandtech.com/print/6465/nintendo-wii-u-teardown)
- [AnandTech forums – Wii U GPU scans](https://forums.anandtech.com/threads/wii-u-gpu-scans-now-up.2299839/latest)
- [NeoGAF – análisis del die de Latte (MEM0, SRAM, Starbuck)](https://www.neogaf.com/forum/showthread.php?p=47300747)
- [LKML – [RFC] Upstreaming Linux for Nintendo Wii U (2022)](https://lkml.iu.edu/hypermail/linux/kernel/2202.0/07669.html)
- [Patchew – [PATCH 00/12] powerpc: Nintendo Wii U support](https://patchew.org/linux/20220302044406.63401-1-ash@heyquark.com/)
- [linuxppc-dev – 32-bit HIGHMEM and game console downstreams (2025)](https://lists.ozlabs.org/pipermail/linuxppc-dev/2025-September/287529.html)
- [t2linux – Nintendo Wii U](https://t2linux.com/hardware/console/Nintendo/WiiU)
- [GitLab – linux-wiiu/linux-loader](https://gitlab.com/linux-wiiu/linux-loader/-/blob/master/README.md)
- [Gentoo wiki – User:Snake/Nintendo Wii U](https://wiki.gentoo.org/wiki/User:Snake/Nintendo_Wii_U)
- [Guía Wii U Linux (2018)](https://Gist.github.com/Alee14/94ff71cd530d75fcb2c50dc065361b75)
- [Wii-Linux NPLL](https://github.com/Wii-Linux/NPLL/wiki)
- [GBAtemp – How to set up ISFShax](https://gbatemp.net/threads/how-to-set-up-isfshax.642258/)

Mac OS X en consolas de Nintendo:
- [MacRumors – Mac OS X Cheetah Successfully Ported to Nintendo Wii (2026)](https://macrumors.com/2026/04/09/mac-os-x-cheetah-nintendo-wii)
- [OSNews – Mac OS X 10.0 Cheetah ported to Nintendo Wii](https://www.osnews.com/story/144756/mac-os-x-10-0-cheetah-ported-to-nintendo-wii/)
- [Hackster – wiiMac de Bryan Keller](https://www.hackster.io/news/bryan-keller-brings-apple-s-mac-os-x-to-a-whole-new-platform-the-nintendo-wii-c8481de9dd6e)
- [GitHub – Wiintosh](https://github.com/Wiintosh/Wiintosh)

macOS Ventura y XNU:
- [Dortania – macOS 13: Ventura (AVX2, CryptexFixup)](https://dortania.github.io/OpenCore-Install-Guide/extras/ventura.html)
- [Khronokernel – macOS Ventura and the new dyld shared cache system](https://khronokernel.com/macos/2022/06/22/VENTURA-DYLD.html)
- [threedots.ovh – cachés x86_64 / x86_64h en Ventura](https://threedots.ovh/blog/?p=453)
- [Eclectic Light – How Cryptexes are changing macOS Ventura](https://eclecticlight.co/2023/04/05/how-cryptexes-are-changing-macos-ventura/)
- [KVM-Opencore v19 (CryptexFixup)](https://newreleases.io/project/github/thenickdude/KVM-Opencore/release/v19)
- [Apple Developer Forums – Where can I get xnu sources for Ventura?](https://developer.apple.com/forums/thread/718382)
- [Tabla de builds de macOS 13 / versiones de xnu](https://wiki.riteme.site/wiki/MacOS_13)
- [Apple open source – xnu-1228 osfmk/ppc](https://opensource.apple.com/source/xnu/xnu-1228/osfmk/ppc)
- [AppleInsider – Snow Leopard no soporta PowerPC](https://appleinsider.com/articles/08/06/11/official_mac_os_x_snow_leopard_doesnt_support_powerpc_macs.html)
- [Apple – About the Rosetta translation environment](https://developer.apple.com/documentation/apple-silicon/about-the-rosetta-translation-environment)
- [Apple Developer Forums – Rosetta y AVX](https://developer.apple.com/forums/thread/652140)
- [OSX-KVM](https://github.com/kholia/OSX-KVM)
- [Andrew Somlo – Running Mac OS X as a QEMU/KVM Guest (AppleSMC)](https://www.contrib.andrew.cmu.edu/~somlo/OSXKVM/index_old.html)
- [Unraid forums – red de macOS en Q35 (informes que se contradicen)](https://forums.unraid.net/profile/98317-thierrylc/content/)
- [Eclectic Light – How Apple limits VMs (licencia)](https://eclecticlight.co/2022/08/04/virtualisation-on-apple-silicon-macs-8-how-apple-limits-vms/)

QEMU y hosts de 32 bits:
- [QEMU – meson: Disallow 64-bit on 32-bit emulation (patch v4 8/9, 2025)](https://patchwork.kernel.org/project/qemu-devel/patch/20250203031821.741477-13-richard.henderson@linaro.org/mbox)
- [QEMU – commit "Disallow 64-bit on 32-bit KVM emulation"](https://qemu.googlesource.com/qemu/+/33614fa3105c3b348d512e0ec466c82bf322e45c)
- [QEMU – [PULL 04/54] meson: Reject 32-bit hosts (2026)](https://patchew.org/QEMU/20260118220414.8177-1-richard.henderson@linaro.org/20260118220414.8177-5-richard.henderson@linaro.org)
- [Phoronix – QEMU 11.0 Could Finish Removing 32-bit Host CPU Support](https://www.phoronix.com/news/QEMU-Patches-Drop-32-bit-Host)
- [QEMU – docs/about/deprecated.rst](https://qemu.googlesource.com/qemu/+/refs/heads/master/docs/about/deprecated.rst)
