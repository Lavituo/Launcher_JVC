# JVC Clean TV (`v0.5.0`)

Launcher independiente, minimalista y de bajo consumo para **Android TV 11**, diseñado específicamente para televisores **JVC 2K ISDB TV** con recursos limitados (Realtek RTD2841A, ARMv7 32-bit, 1,5 GB de RAM, 1280 × 720, 4 GB de almacenamiento interno).

- **Sin root ni modificaciones de firmware**: funciona como una app estándar seleccionable como launcher predeterminado.
- **Google TV Launcher intacto**: puedes alternar entre **JVC Clean TV** y **Google TV** en cualquier momento.
- **100 % offline y privado**: no declara permiso `INTERNET`, no contiene publicidad, no tiene telemetría ni servicios permanentes en segundo plano.
- **Bajo consumo real**: ~44–54 MB PSS en Android TV 11 frente a >200 MB de launchers convencionales.

---

## 1. Hardware objetivo y compatibilidad

| Parámetro | Especificación |
| --- | --- |
| Televisor probado físicamente | JVC 2K ISDB TV |
| Sistema operativo | Android TV 11 (API 30) — `minSdk = 30`, `targetSdk = 34`, `compileSdk = 35` |
| Procesador / ABI | Realtek RTD2841A · ARMv7 32-bit (`armeabi-v7a`) |
| Memoria RAM | 1,5 GB |
| Pantalla | 1280 × 720 px @ 213 dpi (`tvdpi` ≈ `960 × 540 dp`) |
| Almacenamiento interno | 4 GB |
| Stack técnico | Kotlin · Android Views + XML · ViewBinding · RecyclerView 1.3.0 · SharedPreferences (sin Jetpack Compose) |

---

## 2. Resumen completo de fases implementadas

### Fase 1 — Estructura base, rol HOME y diagnóstico
- Estructura Android nativa con Gradle 9.3.1, `minSdk = 30` y filtro estricto `abiFilters += "armeabi-v7a"`.
- Registro oficial como aplicación `HOME` (`CATEGORY_HOME` + `CATEGORY_DEFAULT`) y acceso manual (`CATEGORY_LEANBACK_LAUNCHER` + `CATEGORY_LAUNCHER`), con `launchMode="singleTask"` y `stateNotNeeded="true"`.
- Declaración de `<queries>` para visibilidad de paquetes en Android 11 sin permisos invasivos.
- Tema oscuro `#101114` / `#191B20` / `#22252C` con acento dorado `#D4AF70` y diagnóstico local de hardware y `PackageManager`.

### Fase 2 — Descubrimiento de aplicaciones, favoritos y lanzamiento seguro
- Descubrimiento en hilo secundario (`SingleThreadExecutor`) priorizando `CATEGORY_LEANBACK_LAUNCHER` con respaldo a `CATEGORY_LAUNCHER`, excluyendo servicios internos sin interfaz.
- Caché acotada en memoria `AppIconCache` (`LruCache` de 64 iconos reales de paquetes, sin emojis) liberada en `onTrimMemory`.
- Sistema de favoritos ordenados y sin duplicados en `SharedPreferences` (`LauncherPreferences`), resistente a reinicios y desinstalaciones.
- Lanzamiento seguro con manejo de paquetes desinstalados, deshabilitados o sin actividad principal.
- Actualización reactiva ante instalaciones/desinstalaciones mediante `BroadcastReceiver` ligado únicamente al ciclo de vida de `MainActivity`.

### Fase 3 y 3.1 — Explorador de archivos, Administrador de APK y Almacenamiento
- **Módulo 1 — Explorador de archivos (`FileExplorerActivity`)**:
  - Panel lateral de ubicaciones (Descargas, Almacenamiento compartido, unidades USB montadas mediante `StorageManager` y carpetas vinculadas por SAF `DocumentsContract`).
  - Ordenación por nombre, tamaño y fecha; apertura de archivos compatibles mediante `FileProvider` (`content://`); creación de carpetas (diálogo anclado sobre el teclado virtual de Android TV con `flagNoExtractUi`); menú contextual y eliminación con confirmación explícita.
  - `PathSafetyGuard` bloquea explícitamente `/system`, `/vendor`, `/product`, `/data` y directorios privados `Android/data` y `Android/obb`.
- **Módulo 2 — Administrador de APK (`ApkManagerActivity`)**:
  - Escaneo acotado en segundo plano de archivos `.apk` en Descargas, espacio compartido, USB y SAF.
  - Inspección previa (`PackageManager.getPackageArchiveInfo`) mostrando nombre, paquete, versión, tamaño, fecha, icono real (caché `LruCache` de 32 entradas) y compatibilidad con Android 11.
  - Instalación exclusivamente mediante el instalador oficial de Android (`com.google.android.packageinstaller`) guiando al usuario a *Fuentes desconocidas* cuando falte autorización.
  - Eliminación confirmada únicamente del archivo `.apk` descargado (nunca desinstala aplicaciones del sistema).
- **Módulo 3 — Almacenamiento y limpieza manual (`StorageActivity`)**:
  - Métricas reales mediante `StatFs` (capacidad total, espacio ocupado, libre, porcentaje y barra dorada) y estado de unidades USB montadas.
  - Accesos rápidos a **Descargas** y **Archivos APK**.
  - Limpieza manual selectiva por categorías (**Grandes ≥20 MB**, **APK**, **Antiguos >30 días**) con multi-selección DPAD y confirmación previa obligatoria (sin borrado automático, sin tocar cachés privadas ni prometer liberar RAM).
- **Fase 3.1**: ajuste quirúrgico de centrado, altura uniforme y alineación DPAD en todos los botones y diálogos de los 3 módulos.

### Fase 4 — Rediseño premium de la pantalla principal
- **Barra superior DPAD**: logotipo **JVC Clean TV**, 5 pestañas (`Inicio`, `Favoritos`, `Aplicaciones`, `Archivos`, `Ajustes`) con cápsula dorada activa y reloj + fecha nativos (`TextClock`).
- **Banner panorámico de bienvenida**: imagen local optimizada (`drawable-nodpi/bg_hero_default.jpg`, ~26 KB, 0 red), capa oscura y arco metálico dorado `#D4AF70`.
- **Tus favoritos**: fila horizontal con iconos reales, foco dorado y tarjeta **`+ Agregar`** que abre un selector modal DPAD conectado a `LauncherPreferences`.
- **Aplicaciones recientes**: fila horizontal alimentada por `RecentAppsStore` (registra únicamente lanzamientos hechos desde JVC Clean TV, máx. 12 entradas sin duplicados, con botón **Limpiar historial** y acceso **`Ver todas →` / `Todas las apps`**).
- **Panel lateral derecho**: información real obtenida por APIs oficiales (`Build.MODEL`, `Build.VERSION.RELEASE`, RAM total y almacenamiento `StatFs`) + tarjeta **Accesos rápidos** (**Archivos**, **Descargas**, **Limpiar**).
- **Menú Ajustes y utilidades**: acceso centralizado a Fondo de pantalla, Ajustes del televisor, Selector de launcher predeterminado, Administrador de APK y Diagnóstico del sistema.

### Módulo adicional (`v0.5.0`) — Fondos de pantalla y transparencia adaptable
- Selección de imágenes **JPG, JPEG, PNG y WebP** desde el almacenamiento del televisor, unidades **USB** y selector del sistema (`ACTION_OPEN_DOCUMENT` cuando la ROM dispone de `DocumentsUI`).
- Vista previa 16:9 en vivo con mini-dashboard translúcido y controles DPAD para ajustar **Transparencia de paneles (`0%–70%`)** y **Oscurecimiento del fondo (`15%–80%`)**.
- Decodificación optimizada (`inJustDecodeBounds` + `inSampleSize` + `RGB_565` máx. `1280×720` ≈ `1.8 MB` RAM), persistencia en copia local optimizada (sobrevive desconexión de USB y reinicios) y botón **Restaurar original**.
- Conserva intactos los iconos originales de todas las aplicaciones y el foco dorado `#D4AF70`.

---

## 3. Instalación en el televisor

### Opción A — Instalar el APK publicado desde GitHub Releases por ADB (recomendada)

1. Descarga el archivo **`JVC-Clean-TV-v0.5.0-android11-armv7.apk`** desde la pestaña **[Releases](https://github.com/Lavituo/Launcher_JVC/releases)** de este repositorio.
2. En tu televisor Android TV:
   - Ve a **Ajustes > Preferencias del dispositivo > Información**.
   - Pulsa **OK** 7 veces sobre **Compilación** hasta activar las **Opciones de desarrollador**.
   - Entra en **Opciones de desarrollador** y activa **Depuración por USB / Depuración de red**.
   - Anota la IP del televisor en **Ajustes > Red e Internet** (ejemplo: `192.168.0.2`).
3. Desde tu computadora (PowerShell / terminal con `adb`):
   ```powershell
   adb connect 192.168.0.2:5555
   adb devices
   ```
   Acepta el aviso de autorización ADB en la pantalla del televisor.
4. Instala el APK sin modificar nada del sistema:
   ```powershell
   adb install -r "JVC-Clean-TV-v0.5.0-android11-armv7.apk"
   ```
5. Abre **JVC Clean TV**:
   ```powershell
   adb shell am start -n com.jvccleantv.launcher/.ui.MainActivity
   ```
6. **Establecer como launcher predeterminado (reversible en cualquier momento)**:
   - Dentro de **JVC Clean TV**, ve en la barra superior a **Ajustes → Elegir launcher predeterminado**.
   - Elige **JVC Clean TV** (para volver al sistema original en cualquier momento, repite el paso y elige **Google TV**).
   - *Nota*: selecciona únicamente **JVC Clean TV** o **Google TV**; no elijas componentes internos del fabricante (como `rktkeyintercdpservice`).

### Opción B — Instalar desde memoria USB
1. Copia `JVC-Clean-TV-v0.5.0-android11-armv7.apk` en un pendrive USB.
2. Conéctalo al televisor y ábrelo desde un gestor de archivos en el TV (autorizando *Instalar apps desconocidas* si Android lo solicita).

### Desinstalación limpia (opcional)
```powershell
adb uninstall com.jvccleantv.launcher
```
Al desinstalar, Android TV vuelve automáticamente a Google TV Launcher.

---

## 4. Compilación desde el código fuente

### Requisitos
- Android SDK con `platforms;android-35` y `build-tools;35.0.0` (o `36.0.0`).
- JDK 17 o superior (probado con JDK 21 y OpenJDK 25).

### Pasos
1. Clona el repositorio:
   ```powershell
   git clone https://github.com/Lavituo/Launcher_JVC.git
   cd Launcher_JVC
   ```
2. Crea tu archivo local `local.properties` (ignorado por Git) apuntando a tu SDK:
   ```properties
   sdk.dir=C\:\\Android\\Sdk
   ```
3. Compila el APK:
   ```powershell
   # Windows PowerShell
   .\gradlew.bat assembleDebug

   # Linux / macOS
   ./gradlew assembleDebug
   ```
   El APK se genera en `app/build/outputs/apk/debug/app-debug.apk`.

---

## 5. Permisos, arquitectura y notas de seguridad

### Permisos declarados en `AndroidManifest.xml`
- `REQUEST_INSTALL_PACKAGES`: invoca el instalador oficial de Android cuando el usuario confirma instalar un APK local.
- `MANAGE_EXTERNAL_STORAGE`: mecanismo oficial en Android TV 11 para acceder a Descargas, almacenamiento compartido y USB en televisores cuya ROM omite `DocumentsUI`.
- `READ_EXTERNAL_STORAGE` (`maxSdkVersion="32"`): respaldo de lectura en almacenamiento compartido.
- **No se declara** `INTERNET`, ni permisos de ubicación, ni `SYSTEM_ALERT_WINDOW`, ni servicios en segundo plano.

### Privacidad del repositorio
Este repositorio excluye por diseño mediante `.gitignore`:
- `local.properties` y rutas locales del entorno.
- Archivos de compilación (`.gradle/`, `build/`, `app/build/`, `*.apk`, `*.aab`).
- Claves privadas, keystores, certificados y secretos (`*.jks`, `*.keystore`, `*.p12`, `*.pem`, `*.key`, `keystore.properties`, `.env`).
