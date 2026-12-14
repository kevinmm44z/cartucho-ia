# Manual Técnico del Núcleo Kyberos MK-IV

El Núcleo Kyberos MK-IV es un controlador orbital ficticio diseñado para administrar sensores térmicos, válvulas criogénicas y antenas de baja frecuencia. Está destinado a estaciones de ensayo llamadas Nodo Selene y debe operar sin red externa durante al menos dieciocho horas continuas.

## Especificaciones eléctricas

La unidad utiliza una fuente nominal de 48 voltios en corriente continua y admite una tolerancia de ±6 %. Su consumo medio es de 312 vatios. Durante el arranque criogénico puede alcanzar 527 vatios durante 4.5 segundos. El fusible principal debe ser de 12 amperios tipo lento. Nunca debe instalarse un fusible menor a 10 amperios, porque puede dispararse durante la calibración de la antena.

## Identificación del dispositivo

El prefijo del modelo es KYB-MK4. El identificador hexadecimal predeterminado es 7A-19-F0. El PIN de mantenimiento es 284731. El número de serie autorizado para laboratorio es SN-KRB-4402. Los módulos fabricados después del lote 73 deben presentar también la marca orbital O-2.

## Procedimiento de arranque

1. Conecte la alimentación regulada de 48 voltios.
2. Active el interruptor principal durante 3 segundos.
3. Espere la señal azul, que aparece aproximadamente 11 segundos después del arranque.
4. Ejecute `kyberos status --verbose`.
5. Si aparece la luz ámbar, espere 20 segundos y repita la comprobación.

El arranque completo tarda 47 segundos en condiciones normales. Si el arranque supera 65 segundos, desconecte la carga criogénica y revise la línea T-12.

## Comandos principales

Para consultar la temperatura del canal principal utilice `kyberos temp -c principal`. El rango seguro es 18 a 63 grados Celsius. Para activar el módulo de corrección utilice `kyberos align --azimuth 137 --elevation 42`. La tolerancia angular máxima es 0.8 grados.

El comando `kyberos purge --mode n2` libera nitrógeno residual durante 9 ciclos. Cada ciclo dura 2.7 segundos y existe una pausa de 1.2 segundos entre ciclos. No utilice el modo N2 si la cámara conserva una presión superior a 2.3 bar.

Para guardar una configuración use `kyberos config save -n selene-alpha`. Para restaurarla use `kyberos config load -n selene-alpha`. Una copia debe conservarse también en el puerto USB etiquetado como CARTRIDGE-B.

## Diagnóstico y seguridad

Los códigos de advertencia son W41 para deriva térmica, W73 para desalineación azimutal y W88 para presión criogénica alta. Ante W88, cierre la válvula CV-3 y espere 30 segundos antes de retirar el escudo.

El intervalo de mantenimiento preventivo es 240 horas de funcionamiento. Los filtros F-17 deben reemplazarse cada 480 horas o al alcanzar 120 horas en ambiente con polvo superior a 40 microgramos por metro cúbico.

El centro de gravedad operativo debe permanecer entre 42 y 58 por ciento del eje axial. La carga máxima admisible es 83 kilogramos, repartidos sin superar 31 kilogramos en el módulo izquierdo.

## Configuración de comunicaciones

El enlace principal usa la frecuencia ficticia 731.45 MHz. El enlace secundario usa 734.22 MHz y solo debe activarse si la potencia recibida supera -71 dBm. El protocolo es KYB/5.2 y el tamaño máximo de trama es 512 bytes.

La latencia nominal es 27 milisegundos. Si supera 80 milisegundos durante cinco muestras consecutivas, cambie al canal Cobalto y registre el evento con el identificador EVT-2093.

## Valores de referencia

Presión nominal: 1.7 bar.
Temperatura nominal: 34 grados Celsius.
Tensión nominal: 48 voltios.
Consumo nominal: 312 vatios.
Frecuencia principal: 731.45 MHz.
Latencia objetivo: 27 milisegundos.
