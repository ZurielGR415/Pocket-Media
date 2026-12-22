# MediaPocket

Utilidad gratuita y de código abierto para Android (10+) diseñada para **archivar y gestionar enlaces multimedia públicos en el propio dispositivo**, sin servidores intermedios ni rastreo.

## Descarga directa (Android 10+)

[![Descargar APK](https://img.shields.io/badge/Descargar_APK-MediaPocket--latest.apk-0F766E?style=for-the-badge&logo=android&logoColor=white)](https://github.com/ZurielGR415/Pocket-Media/releases/download/latest/MediaPocket-latest.apk)

- **1 clic, sin iniciar sesión y sin `.zip`:** descarga directa de [`MediaPocket-latest.apk`](https://github.com/ZurielGR415/Pocket-Media/releases/download/latest/MediaPocket-latest.apk) (actualizado automáticamente en cada `push` a `main`).
- **Instalación:** al abrir el APK en tu teléfono, si Android lo solicita, activa *«Instalar apps desconocidas»* para tu navegador o gestor de archivos.
- **Todas las versiones:** consulta [Releases](https://github.com/ZurielGR415/Pocket-Media/releases).

> **Aviso legal importante:** MediaPocket es una herramienta de uso personal y local. Úsala únicamente con contenido propio, de dominio público, bajo licencias abiertas o para el que cuentes con autorización expresa de su titular. Revisa [DISCLAIMER.md](DISCLAIMER.md) antes de usar o redistribuir la aplicación.

## Características principales

- **100% local en el dispositivo:** no utiliza servidores propios, proxies ni APIs intermediarias.
- **Integración nativa con «Compartir»:** selecciona *MediaPocket* desde el menú compartir del sistema para abrir la pantalla principal con la URL ya analizada.
- **Vista previa completa antes de descargar:** miniatura, título, autor, duración y enlace original verificable.
- **Selector manual de formato y resolución:** elige entre las resoluciones de video MP4 disponibles (por ejemplo 1080p, 720p, 480p, 360p o mejor calidad disponible) o extracción de solo audio (`M4A` / `MP3`).
- **Descargas en segundo plano:** administradas con `WorkManager` y notificación de progreso con botón de cancelación.
- **Almacenamiento limpio (Scoped Storage):** guarda los archivos en `Movies/MediaPocket` o `Music/MediaPocket` usando `MediaStore`, sin permisos invasivos.
- **Historial local persistente (Room):** abre/reproduce archivos, comparte, consulta el enlace de origen o elimina entradas (con opción de borrar también el archivo).
- **Motor local actualizable:** permite actualizar el extractor integrado desde la pantalla de *Ajustes* (canal estable).
- **Bilingüe y adaptable:** interfaz en **español** e **inglés** con Material 3 y modo claro/oscuro/color dinámico automático.

## Enfoque de cumplimiento y privacidad

- **Sin elusión técnica:** la aplicación rechaza enlaces protegidos con DRM (`has_drm`), contenido privado o que requiera inicio de sesión. No usa cookies, credenciales ni técnicas para evadir captchas o controles de acceso.
- **Atribución y marcas de agua intactas:** no incluye funciones para eliminar marcas de agua ni alterar metadatos de autoría; cada registro del historial conserva el autor y la URL original.
- **Sin afiliación con terceros:** *MediaPocket* es un proyecto independiente sin relación con plataformas de terceros.
- **Solo HTTPS:** el sanitizador de enlaces descarta esquemas inseguros, rutas locales e IPs privadas, y limpia parámetros de rastreo comunes (`utm_*`, `si`, `ref`, etc.).

## Arquitectura y tecnologías

| Capa | Tecnología |
| :--- | :--- |
| Lenguaje / UI | Kotlin 2.0.21, Jetpack Compose, Material 3 |
| Arquitectura | Domain (Kotlin puro) + Data + WorkManager + ViewModel/StateFlow |
| Motor multimedia local | `youtubedl-android` (`0.18.1`) + `FFmpeg` embebido |
| Persistencia local | Room (historial) + Jetpack DataStore (preferencias) |
| Almacenamiento | `MediaStore` API (`minSdk 29` / Android 10+) |
| Imágenes | Coil Compose |
| CI / Releases | GitHub Actions (`gradle/actions/setup-gradle@v4`, Gradle `8.11.1`) |

### Estructura del proyecto

```text
MediaPocket/
├── app/
│   └── src/
│       ├── main/java/com/mediapocket/app/
│       │   ├── domain/          # UrlSanitizer, FilenameSanitizer, MediaInfoParser, modelos
│       │   ├── data/            # Engine local, Room DB, MediaStoreExporter, DataStore
│       │   ├── worker/          # DownloadWorker (Foreground Service dataSync)
│       │   └── ui/              # Home, History, Settings, Onboarding, Theme
│       └── test/java/com/mediapocket/app/  # Tests unitarios con datos sintéticos
├── .github/workflows/
│   ├── android-ci.yml           # Tests, Lint y APK debug en push/PR
│   └── release.yml              # APK release firmado + SHA256SUMS en tags v*.*.*
├── LICENSE                      # GNU GPL v3.0
├── DISCLAIMER.md                # Aviso legal y alcance no-DRM
└── CONTRIBUTING.md              # Guía para contribuciones limpias
```

## Compilación local (Android Studio)

### Requisitos
- **Android Studio** (Ladybug o superior recomendado)
- **JDK 17**
- **Android SDK 35** (`minSdk = 29`, `targetSdk = 35`)

### Pasos
1. Clona este repositorio y ábrelo en Android Studio.
2. Permite la sincronización de Gradle (`8.11.1`).
3. Ejecuta las pruebas unitarias o compila el APK debug desde Android Studio o con:
   ```bash
   gradle testDebugUnitTest lintDebug assembleDebug
   ```
   *(Este repositorio no incluye binarios `gradle-wrapper.jar`; GitHub Actions instala Gradle `8.11.1` automáticamente y Android Studio puede generar el wrapper local si lo deseas.)*

## Publicación automática de APKs en GitHub Releases

El flujo [`.github/workflows/release.yml`](.github/workflows/release.yml) compila, firma y publica el APK con su archivo `SHA256SUMS.txt` cada vez que creas un tag semántico (`v1.0.0`, `v1.1.0`, etc.).

### 1. Genera un keystore de firma (en tu equipo, **nunca** lo subas al repo)

```bash
keytool -genkeypair -v \
  -keystore release.jks \
  -alias mediapocket \
  -keyalg RSA \
  -keysize 2048 \
  -validity 10000
```

### 2. Codifica el keystore en Base64

- **Linux / macOS:** `base64 -w 0 release.jks` (o `base64 -i release.jks | tr -d '\n'`)
- **Windows (PowerShell):**
  ```powershell
  [Convert]::ToBase64String([IO.File]::ReadAllBytes("release.jks")) | Set-Clipboard
  ```

### 3. Configura los *Secrets* del repositorio

En GitHub → **Settings → Secrets and variables → Actions → New repository secret**, añade:

| Secret | Descripción |
| :--- | :--- |
| `KEYSTORE_BASE64` | Contenido de `release.jks` codificado en Base64 |
| `KEYSTORE_PASSWORD` | Contraseña del archivo keystore |
| `KEY_ALIAS` | Alias de la llave (por ejemplo, `mediapocket`) |
| `KEY_PASSWORD` | Contraseña de la llave privada |

### 4. Publica una versión

```bash
git tag v1.0.0
git push origin v1.0.0
```

## Licencia

Este proyecto se distribuye bajo la licencia **GNU General Public License v3.0 (GPL-3.0)** para mantener total compatibilidad de distribución binaria con `youtubedl-android` y `FFmpeg`. Consulta el archivo [LICENSE](LICENSE) para ver el texto íntegro.

## Contribuciones

Lee [CONTRIBUTING.md](CONTRIBUTING.md) antes de abrir un Pull Request. No se aceptan PRs que incluyan enlaces protegidos por derechos de autor en pruebas o documentación, ni cambios orientados a eludir DRM o controles de acceso.
