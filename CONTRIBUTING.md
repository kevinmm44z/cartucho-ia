# Cómo contribuir a Cartucho IA

¡Gracias por tu interés en mejorar la IA local offline con memoria externa `.engram`!

## Formas útiles de contribuir
1. **Reportar pruebas en tu teléfono Android:** abre un issue con modelo de teléfono, versión de Android, RAM total, modelo GGUF probado y si hubo errores o cierres.
2. **Proponer cartuchos comunitarios `.engram`:** comparte paquetes educativos abiertos (ciencia, programación, electrónica, idiomas, etc.) con licencia compatible.
3. **Mejorar código o pruebas unitarias:** añade tests en `android-app/app/src/test/java/com/cartuchoengram/` y asegúrate de que pasen antes de enviar tu PR.
4. **Traducciones y documentación:** mejoras a `README.md`, `README.en.md` y guías paso a paso.

## Reglas básicas
- **Cero resultados inventados:** todo benchmark debe indicar el dispositivo físico exacto donde se midió.
- **Prioridad offline:** cualquier función nueva debe funcionar sin internet (salvo descargas explícitas de modelos).
- **Compilar y verificar:**

```bash
cd android-app
./gradlew testDebugUnitTest assembleDebug --no-daemon
```
