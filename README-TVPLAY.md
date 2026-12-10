# TVPLAY — adaptación del reproductor SERFF/iptv-app al panel VYBRA

TVPLAY es el reproductor de TV del ecosistema VYBRA. Toma como base el
proyecto open-source **SERFF/iptv-app** (Apache License 2.0, ver `LICENSE`
y el crédito en `README.md`) y lo integra con el panel VYBRA que ya usan
VYBRA (música), VYBRA TUBE (TV), Vybra Tube (celular) y VYBRA IPTV: un
mismo código de 8 dígitos por cliente, administrado desde el mismo panel
y el mismo proyecto de Supabase (`simpmusic-clientes`).

## Cambios realizados (rama `tvplay`)

### 1. Rebranding
- Nombre visible de la app: **TVPLAY** (`app_name` en `strings.xml`).
- `applicationId` y `namespace`: **`com.vybra.tvplay`**.
- El paquete Kotlin completo se renombró de `nl.vanvrouwerff.iptv` a
  `com.vybra.tvplay` (código y tests), y el proyecto Gradle pasó a
  llamarse `tvplay`.
- Acento visual de marca VYBRA: violeta `#9D2CFF` (acento principal del
  theme y de `colors.xml`) y cyan `#22D3EE` (acento secundario).
- Se mantiene la licencia Apache 2.0 y el crédito al proyecto original.

### 2. Puerta de activación VYBRA (`gate/ActivationGate.kt`)
Portada de la puerta ya probada de VYBRA IPTV, adaptada al stack de este
repo (Compose for TV, theme propio, sin depender del CrashLog ni del
theme de VYBRA IPTV):

- Pantalla de ingreso del código de 8 dígitos, pensada para TV/D-pad:
  el campo arranca con foco, teclado numérico y botón INGRESAR grande.
- Validación contra Supabase con la RPC `validar_codigo_app`
  (`p_app = 'iptv'`, `p_device = ANDROID_ID`, misma anon key que las
  demás apps VYBRA).
- Resultados manejados con los mensajes en español de siempre:
  `ok`, `no_existe`, `vencido`, `desactivado`, `otro_dispositivo`
  (máximo 4 dispositivos por app) y `sin_conexion`.
- El código válido queda guardado en SharedPreferences
  (`activacion` / `codigo_guardado`), igual que en las demás apps.

### 3. Flujo nuevo (sin wizard de carga manual)
- Al abrir: si no hay código guardado válido → pantalla de código.
- Al validar **OK** → la app configura sola su fuente M3U (punto 4) y
  entra directo a la home del reproductor.
- El wizard original que le pedía al usuario cargar su M3U/Xtream
  **ya no es el paso inicial**. El código Xtream del repo no se borró:
  sigue disponible desde Ajustes para quien lo necesite, pero el
  cliente de TVPLAY no tiene que cargar ninguna fuente a mano.
- **Revalidación cada 60 segundos**, en dos lugares:
  - `MainActivity`: si el panel rechaza el código, lo borra y vuelve a
    la pantalla de código.
  - `PlayerActivity`: mismo chequeo mientras se reproduce; ante un
    rechazo frena la reproducción (`stopPlayback()`), vuelve a
    `MainActivity` y cierra el reproductor.
  - Un corte de red (`sin_conexion`) **no** expulsa al cliente.

### 4. Fuente remota desde el panel
Tras validar, la app busca la URL de la playlist en el panel:

1. Lee vía REST de Supabase la tabla **`tvplay_config`**
   (fila `clave = 'playlist_url'`), con la anon key (solo lectura).
2. Si la tabla no existe, la fila está vacía o el valor no es una URL
   http(s), usa el fallback
   `https://iptv-org.github.io/iptv/countries/ar.m3u`
   (lista pública de Argentina de iptv-org).
3. Escribe esa URL con el mecanismo de fuentes propio del repo
   (`SettingsStore.saveM3u` → `SourceConfig.M3u` en DataStore), así el
   resto del reproductor funciona sin cambios. Si la URL ya cargada es
   la misma, no reescribe nada para no invalidar la caché del catálogo.

## Cómo se activa (cliente final)

1. Instalar TVPLAY en el Android TV / TV Box.
2. Al abrirla pide el **código de 8 dígitos del panel VYBRA** (el mismo
   de las demás apps; en el panel corresponde a la plataforma TVPLAY,
   clave interna `iptv`).
3. Con el código válido, la app descarga sola la lista del panel y
   muestra los canales. Nada más que configurar.

## Cómo cambiar la lista desde el panel

La URL de la playlist vive en Supabase, no en la APK:

1. Cargar una sola vez la extensión
   `~/workspace/simpmusic-codigos/supabase/15-tvplay-config.sql`
   en el proyecto `simpmusic-clientes` (crea la tabla `tvplay_config`
   con lectura pública y escritura solo `service_role`, y el valor
   inicial de `playlist_url`). **Todavía NO está cargada.**
2. Para cambiar la lista de todos los clientes, editar el valor:

   ```sql
   update public.tvplay_config
      set valor = 'https://.../mi-lista.m3u',
          actualizado_en = now()
    where clave = 'playlist_url';
   ```

3. Las apps la toman en el próximo arranque/activación, sin recompilar.

> Recordatorio del proyecto: cargar solo listas públicas u oficiales, o
> listas que Mathias esté autorizado a distribuir.

## Pendientes

- **Compilar el APK**: requiere **JDK 17 o 21 + Android SDK** (AGP del
  repo no soporta JDK 25). En esta VM **Java no está instalado** y no se
  instaló a propósito: la adaptación se verificó sin compilar (revisión
  de referencias e imports, ver abajo). El paso siguiente es instalar el
  JDK, correr `./gradlew assembleDebug` (o la build de release con la
  keystore de `local.properties`) y probar en un TV real.
- **Cargar el SQL 15** en Supabase (sin eso la app usa la lista por
  defecto de iptv-org Argentina, que es el mismo valor inicial).
- **Pushear la rama `tvplay`** al fork de GitHub
  (`electrodomainok-dotcom/vybra-tvplay`): en esta corrida los cambios
  quedaron commiteados solo en local.
- Probar en hardware real el foco D-pad de la pantalla de código y el
  corte en vivo de la revalidación de 60 s (dar de baja un código desde
  el panel mientras reproduce).
- El selector de perfiles y los textos generales del reproductor siguen
  en el idioma original del repo; traducirlos no formó parte de esta
  adaptación.

