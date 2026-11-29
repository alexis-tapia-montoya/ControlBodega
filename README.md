# ControlBodega - Sistema Móvil de Gestión de Inventario con Biometría Facial y Firebase Cloud

Aplicación móvil nativa desarrollada en **Android (Java)** diseñada para el control, auditoría y trazabilidad de entradas, salidas y bajas de stock en tiempo real. Incorpora un motor de autenticación híbrido con **Google Firebase** (`Authentication`, `Realtime Database`, `Cloud Storage`) y reconocimiento facial sobre el dispositivo utilizando **CameraX** y **Google ML Kit**, almacenamiento relacional local con **SQLite**, evidencia fotográfica segura con **`FileProvider`**, trazabilidad de acciones por operario y control de navegación seguro.

---

## Ficha del Proyecto
- **Nombre de la Aplicación:** ControlBodega
- **Desarrollador:** Alexis Gabriel Tapia Montoya
- **Asignatura:** Programación Android (IEI-093) — Avance Final & Defensa
- **Institución:** Instituto Profesional Santo Tomás
- **SDK Mínimo:** API 24 (Android 7.0 Nougat) / Target SDK 34

---

## Propósito y Características Principales

**ControlBodega** resuelve la necesidad de controlar ingresos (`INGRESO`), despachos (`RETIRO`) y bajas (`ELIMINACION`) de mercadería en almacenes, asociando cada movimiento de forma inmutable al operario autenticado en turno y combinando persistencia local offline con sincronización en la nube.

- **Autenticación Dual (Cloud + Biometría On-Device):** Acceso mediante correo electrónico y contraseña gestionado por **Firebase Authentication** (con persistencia automática de sesión JWT) y acceso biométrico mediante reconocimiento facial nativo en tiempo real con **CameraX + Google ML Kit**.
- **Biometría Facial en el Dispositivo (On-Device):** Extracción de descriptores y puntos clave faciales (*landmarks*) mediante Google ML Kit y comparación basada en **distancia euclidiana**.
- **Gestión CRUD Completa en Tiempo Real:** Alta, lectura reactiva (`ValueEventListener`), actualización de stock y eliminación de productos por pulsación larga mediante tarjetas dinámicas (`RecyclerView` + `CardView`) con refresco instantáneo en pantalla.
- **Evidencia Fotográfica Segura (`FileProvider` + Storage):** Captura de respaldo visual de mercadería mediante cámara nativa con URI segura (`content://`) y carga asíncrona hacia **Firebase Cloud Storage**.
- **Auditoría y Trazabilidad:** Registro persistente de movimientos (`INGRESO` / `RETIRO` / `ELIMINACION`) tanto en **Firebase Realtime Database** como en **SQLite**, asociando cantidad, marca de tiempo y el usuario en sesión responsable del cambio.
- **Seguridad Integral y Control de Sesión:** Protección contra capturas de pantalla (`FLAG_SECURE`), cierre de turno con confirmación modal (`AlertDialog`), cierre de sesión en Firebase (`mAuth.signOut()`), limpieza de la pila de navegación (`Intent Flags`) e intercepción del botón/gesto Atrás del sistema (`OnBackPressedDispatcher`).

---

## Stack Tecnológico y Dependencias

- **Lenguaje:** Java 17 / Android SDK
- **Backend Cloud (BaaS — Firebase BoM `33.7.0`):**
  - `com.google.firebase:firebase-auth` (Autenticación y persistencia de sesión JWT)
  - `com.google.firebase:firebase-database` (Realtime Database NoSQL y listeners reactivos)
  - `com.google.firebase:firebase-storage` (Almacenamiento de evidencia fotográfica)
- **Arquitectura de Persistencia:** SQLite (`SQLiteOpenHelper`, `BodegaContract`, versionado estructurado v3) + Firebase Realtime Database
- **Visión Artificial y Cámara:**
  - `androidx.camera:camera-camera2:1.3.1` (CameraX)
  - `androidx.camera:camera-lifecycle:1.3.1`
  - `androidx.camera:camera-view:1.3.1`
  - `com.google.mlkit:face-detection:16.1.6` (Google ML Kit Face Detection)
  - `androidx.core.content.FileProvider` (Compartición segura de URIs `content://`)
- **Concurrencia:** `ExecutorService` y `Handler(Looper.getMainLooper())` en segundo plano para evitar bloqueos del hilo principal (prevención de errores *ANR*).
- **Diseño UI:** `ConstraintLayout`, `RecyclerView`, `CardView` y componentes Material.

---

## Diagrama de Flujo de Actividades (UI Flow & Intents)

```mermaid
graph TD
    A([Inicio de App]) --> B[LoginActivity: FLAG_SECURE]
    B -->|onStart: Sesión JWT Activa| K[MainActivity: FLAG_SECURE]
    
    subgraph LoginActivity [Autenticación Híbrida y Registro]
        B --> C{Método de Acceso}
        C -->|Correo y Clave| D[FirebaseAuth signInWithEmailAndPassword]
        C -->|Biometría Facial| E[CameraX + ML Kit Face Detection]
        E --> F[Normalización de Landmarks]
        F --> G{Distancia Euclidiana <= 0.22}
        C -->|Rol Administrador| H[Crear Usuario Cloud + Registrar Vector Facial]
        H -->|INSERT / UPDATE| I[(SQLite: ControlBodega.db)]
    end

    D -->|Autenticado| K
    G -->|Rostro Coincide| J[Intent + Extra: USUARIO_ACTUAL]
    D -->|Error| B
    G -->|No Coincide| B

    J --> K

    subgraph MainActivity [Gestión CRUD de Inventario y Auditoría]
        K --> L[ValueEventListener + Respaldo ExecutorService]
        L --> M[Renderizado Instantáneo RecyclerView + CardView]
        K --> F1[Botón Foto: Cámara + FileProvider]
        F1 --> F2[Subida Cloud Storage / Respaldo URI]
        K --> N[Operación: Ingreso / Retiro]
        K --> DEL[Pulsación Larga: Eliminar Producto]
        N -->|Sync Realtime DB + SQLite| CLOUD[(Firebase Realtime DB & Storage)]
        N -->|Respaldo Offline| I
        DEL -->|removeValue + DELETE| CLOUD
        DEL -->|DELETE| I
        K --> O[Cerrar Sesión / OnBackPressed]
        O --> P{Confirmar AlertDialog}
        P -->|Sí| Q[mAuth.signOut + Intent + FLAG_ACTIVITY_CLEAR_TOP]
        P -->|No| K
    end

    Q --> B
```

---

## Modelo Entidad-Relación de Base de Datos (ERD)

```mermaid
erDiagram
    USUARIOS {
        INTEGER _id PK "AUTOINCREMENT"
        TEXT username UK "NOT NULL"
        TEXT password "NOT NULL"
        TEXT face_data "Vector normalizado"
    }

    PRODUCTOS {
        INTEGER _id PK "AUTOINCREMENT"
        TEXT nombre UK "NOT NULL"
        INTEGER cantidad "NOT NULL"
    }

    MOVIMIENTOS {
        INTEGER _id PK "AUTOINCREMENT"
        TEXT producto "NOT NULL"
        TEXT tipo "INGRESO | RETIRO | ELIMINACION"
        INTEGER cantidad "NOT NULL"
        TEXT usuario "NOT NULL"
        TIMESTAMP fecha "DEFAULT CURRENT_TIMESTAMP"
    }

    USUARIOS ||--o{ MOVIMIENTOS : "audita / registra"
    PRODUCTOS ||--o{ MOVIMIENTOS : "historial de stock"
```

### Detalle de Tablas (`BodegaContract` / `BodegaDbHelper`) y Nodos Firebase

#### 1. Tabla `usuarios` + `Firebase Authentication`
| Campo | Tipo | Restricción / Propósito |
| :--- | :--- | :--- |
| `_id` | `INTEGER` | Clave primaria autoincremental |
| `username` | `TEXT` | Correo / Nombre de usuario (Único, Not Null) |
| `password` | `TEXT` | Contraseña del operario (Not Null) |
| `face_data` | `TEXT` | Vector numérico normalizado de características faciales |

#### 2. Tabla `productos` + Nodo `/productos/{pushId}` (Realtime DB)
| Campo | Tipo | Restricción / Propósito |
| :--- | :--- | :--- |
| `_id` / `id` | `INTEGER` / `TEXT` | Clave primaria local / Llave única `push().getKey()` |
| `nombre` | `TEXT` | Nombre del artículo (Único, Not Null) |
| `cantidad` / `stock` | `INTEGER` | Unidades disponibles en bodega (Not Null) |
| `fotoUrl` | `TEXT` | URL HTTPS de Cloud Storage o URI segura `FileProvider` |

#### 3. Tabla `movimientos` + Nodo `/movimientos/{pushId}` (Realtime DB)
| Campo | Tipo | Restricción / Propósito |
| :--- | :--- | :--- |
| `_id` / `id` | `INTEGER` / `TEXT` | Clave primaria local / Llave única `push().getKey()` |
| `producto` | `TEXT` | Artículo modificado |
| `tipo` | `TEXT` | Tipo de operación (`INGRESO`, `RETIRO` o `ELIMINACION`) |
| `cantidad` | `INTEGER` | Unidades alteradas |
| `usuario` | `TEXT` | Operario responsable que inició turno |
| `fecha` / `timestamp` | `TIMESTAMP` / `LONG` | Marca temporal automática (`CURRENT_TIMESTAMP`) |

---

## ¿Cómo Funciona el Reconocimiento Facial?

El flujo biométrico no sube imágenes biométricas crudas a la nube ni almacena fotos directas del rostro; opera 100% de manera local:

1. **Captura y Pipeline:** `CameraX` procesa el flujo de la cámara frontal (`DEFAULT_FRONT_CAMERA`) y entrega los fotogramas al analizador (`ImageAnalysis`) en un hilo de trabajo (`cameraExecutor`).
2. **Detección de Rasgos:** ML Kit identifica la caja delimitadora (*Bounding Box*) y localiza las coordenadas de rasgos clave:
  - Ojo izquierdo y derecho (`FaceLandmark.LEFT_EYE`, `RIGHT_EYE`)
  - Base de la nariz (`FaceLandmark.NOSE_BASE`)
  - Centro inferior de la boca (`FaceLandmark.MOUTH_BOTTOM`)
3. **Normalización del Vector:** Se calculan las posiciones relativas divididas entre el ancho y alto del rostro detectado para generar un descriptor invariante a la distancia de la cámara.
4. **Registro vs. Identificación:**
  - **Modo Registro (Admin):** El vector se serializa a texto y se actualiza en el campo `face_data` del usuario.
  - **Modo Login:** Se calcula la **distancia euclidiana** entre el vector actual y todos los usuarios registrados con rostro:
    $$\text{Distancia} = \sqrt{\sum_{i=1}^{n} (v_{\text{actual}}[i] - v_{\text{guardado}}[i])^2}$$
    Si la menor distancia se encuentra dentro del umbral de tolerancia (`<= 0.22`), el sistema valida la identidad del operario y abre su turno. Si no hay rostros registrados o la distancia excede el margen, el acceso es denegado.

---

## Auditoría de Seguridad Implementada

| Componente | Riesgo Mitigado | Implementación Técnica |
| :--- | :--- | :--- |
| **Firebase Realtime DB & Storage** | Acceso no autorizado a datos en la nube | Reglas de seguridad configuradas exigiendo autenticación activa (`auth != null`) y validación de tipo/tamaño (`image/*`, `< 5 MB`). |
| **SQLite (`BodegaDbHelper`)** | Inyección SQL (`SQLi`) | Uso estricto de consultas parametrizadas (`?` con `selectionArgs`) y `ContentValues`. Cero concatenación de strings. |
| **Manifiesto (`AndroidManifest.xml`)** | Exposición de Componentes y Privilegios | `MainActivity` protegida con `android:exported="false"`. Principio de menor privilegio declarando `CAMERA` e `INTERNET`. |
| **Pantallas Sensibles** | Capturas de pantalla y espionaje en multitarea | Implementación de `WindowManager.LayoutParams.FLAG_SECURE` en `LoginActivity` y `MainActivity`. |
| **Cámara y Archivos** | `FileUriExposedException` (`file://`) | Configuración de `androidx.core.content.FileProvider` (`res/xml/file_paths.xml`) para compartir URIs `content://` seguras al capturar evidencia. |
| **Ciclo de Vida y Sesión** | Acceso no autorizado tras cierre de sesión | Ejecución de `mAuth.signOut()`, limpieza de pila de actividades mediante `FLAG_ACTIVITY_CLEAR_TOP` y `FLAG_ACTIVITY_CLEAR_TASK`, e intercepción de botón atrás con `OnBackPressedDispatcher`. |

---

## Guía de Instalación y Ejecución

1. Clonar el repositorio:
   ```bash
   git clone [https://github.com/alexis-tapia-montoya/ControlBodega.git](https://github.com/alexis-tapia-montoya/ControlBodega.git)
   ```
2. Abrir el proyecto en **Android Studio** (Ladybug o superior).
3. Verificar que el archivo `google-services.json` de Firebase Console esté ubicado dentro de `app/`.
4. Sincronizar dependencias de Gradle (**File -> Sync Project with Gradle Files**).
5. Ejecutar en un dispositivo físico Android (API 24+) con cámara operativa (`Shift + F10`) y conceder el permiso de cámara al iniciar.

---

## Guía de Uso de la Aplicación

### 1. Primer Inicio y Registro de Operarios (Solo Admin)
1. Inicie la aplicación (usuarios locales por defecto: `admin` / `admin123` y `operario1` / `1234`).
2. En la sección **Gestión de Operarios (Solo Admin)**:
  - Ingrese un **Correo electrónico** y **Contraseña** a crear.
  - Ingrese la clave maestra de administrador (`admin123`).
  - Presione **Registrar Usuario** para dar de alta la cuenta en Firebase Authentication y SQLite.
3. Para asociar el rostro:
  - Mantenga el correo/usuario y la clave de administrador ingresados.
  - Presione **2. Escanear y Asociar Rostro**.
  - Conceda los permisos de cámara y encuadre el rostro de frente hasta ver la confirmación en pantalla.

### 2. Inicio de Sesión
- **Método 1 (Cloud Auth):** Ingrese correo y contraseña y presione **Iniciar Sesión** (la sesión persistirá automáticamente al cerrar y reabrir la aplicación).
- **Método 2 (Biometría):** Presione **Ingresar con Reconocimiento Facial** y mire a la cámara frontal. El sistema identificará al operario automáticamente y cargará su sesión.

### 3. Operación CRUD de Bodega y Evidencia Fotográfica
- **Adjuntar Evidencia (`FileProvider`):** Presione **📷 Foto**, capture la fotografía de respaldo y confírmela antes de registrar el movimiento.
- **Ingresar Stock (Create / Update):** Escriba el producto, la cantidad y presione **Ingresar (+)**. Si el producto no existía, se crea automáticamente; si ya existía, suma existencias.
- **Retirar Stock (Update):** Toque una tarjeta de producto de la lista (se autorrellenará en el formulario), escriba la cantidad a despachar y presione **Retirar (-)**. Si no hay suficiente stock, el sistema alertará del error.
- **Eliminar Producto (Delete):** Mantenga presionada (**pulsación larga**) cualquier tarjeta del inventario y confirme en el diálogo para eliminar el registro tanto en Firebase Realtime Database como en SQLite.
- **Lista en Vivo (`RecyclerView` + `CardView`):** Cada tarjeta detalla el producto, el stock actual, el último movimiento registrado (`+X` en verde o `-X` en rojo) y el usuario responsable.

### 4. Cierre de Turno
- Al presionar **Cerrar Sesión** o presionar la flecha/gesto **Atrás** del teléfono, se despliega un diálogo de confirmación. Al aceptar, se cierra la sesión de Firebase (`mAuth.signOut()`), se destruye la sesión local y se limpian las banderas de la pila para impedir retornos no autorizados.

---

## Permisos Requeridos (`AndroidManifest.xml`)

```xml
<uses-permission android:name="android.permission.CAMERA" />
<uses-permission android:name="android.permission.INTERNET" />
<uses-feature android:name="android.hardware.camera" android:required="false" />
```