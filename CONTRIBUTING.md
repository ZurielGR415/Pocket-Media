# Guía de Contribución / Contributing Guide

¡Gracias por tu interés en mejorar **MediaPocket**! Para mantener la calidad técnica y el cumplimiento legal del repositorio, sigue estas normas antes de enviar un Pull Request:

## Reglas obligatorias (cumplimiento y seguridad)

1. **Pruebas y documentación limpias:**
   - Usa **únicamente** URLs sintéticas (`https://example.org/...`), datos simulados (*mocks*) o contenido propio bajo licencia abierta / Creative Commons.
   - **Prohibido** incluir URLs reales de terceros o archivos protegidos por derechos de autor en tests, capturas, ejemplos o mensajes de commit.
2. **Sin elusión técnica ni extracción de contenido privado:**
   - No se aceptan PRs que añadan soporte para DRM, cookies de sesión, inicio de sesión en cuentas de terceros, evasión de captchas/anti-bot ni flags como `--allow-unplayable-formats` o `--no-check-certificates`.
3. **Respeto de atribución y marcas de agua:**
   - No se aceptan opciones destinadas a eliminar marcas de agua o metadatos de autoría.
4. **Identidad neutral:**
   - No incluyas nombres, logotipos ni marcas registradas de redes sociales de terceros en el código, recursos gráficos, documentación o metadatos de la app.
5. **Compatibilidad de licencia:**
   - Al contribuir código, aceptas que se publique bajo la misma licencia **GPL-3.0** del proyecto.

## Flujo recomendado

1. Crea una rama desde `main`: `git checkout -b feat/mi-mejora`.
2. Mantén todos los textos de interfaz sincronizados en:
   - `app/src/main/res/values/strings.xml` (inglés)
   - `app/src/main/res/values-es/strings.xml` (español)
3. Ejecuta las verificaciones antes de abrir el PR:
   ```bash
   gradle testDebugUnitTest lintDebug assembleDebug
   ```
4. Asegúrate de que el workflow `Android CI` pase en verde.
