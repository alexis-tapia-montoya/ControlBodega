package com.example.controlbodega;

import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ExperimentalGetImage;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import android.Manifest;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Color;
import android.graphics.Rect;
import android.media.Image;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import com.example.controlbodega.database.BodegaContract.UsuarioEntry;
import com.example.controlbodega.database.BodegaDbHelper;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.face.Face;
import com.google.mlkit.vision.face.FaceDetection;
import com.google.mlkit.vision.face.FaceDetector;
import com.google.mlkit.vision.face.FaceDetectorOptions;
import com.google.mlkit.vision.face.FaceLandmark;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Actividad de autenticación y gestión de operarios de ControlBodega.
 * Integra Firebase Authentication (persistencia de sesión con JWT) junto con
 * respaldo local en SQLite y reconocimiento facial en tiempo real mediante CameraX y Google ML Kit.
 */
public class LoginActivity extends AppCompatActivity {

    private EditText edtUsuario, edtClave, edtClaveAdmin;
    private Button btnLogin, btnRegistrarUsuario, btnBiometrico, btnRegistrarRostro;
    private TextView txtMensajeLogin;
    private PreviewView previewCamara;

    private static final String CLAVE_MAESTRA_ADMIN = "admin123";
    private static final int CODIGO_PERMISO_CAMARA = 200;

    private FirebaseAuth mAuth;
    private BodegaDbHelper dbHelper;
    private ExecutorService cameraExecutor;
    private ProcessCameraProvider cameraProvider;

    private boolean modoRegistroFacial = false;
    private boolean procesoCompletado = false;
    private String usuarioParaRegistrarRostro = "";

    /**
     * Inicializa la vista de inicio de sesión, instancia FirebaseAuth, aplica FLAG_SECURE
     * y configura los escuchadores para autenticación cloud, local y biométrica.
     *
     * @param savedInstanceState Estado previo guardado de la actividad si fue recreada.
     */
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        //getWindow().setFlags(
                //android.view.WindowManager.LayoutParams.FLAG_SECURE,
               // android.view.WindowManager.LayoutParams.FLAG_SECURE
        //);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_login);

        mAuth = FirebaseAuth.getInstance();
        dbHelper = new BodegaDbHelper(this);
        cameraExecutor = Executors.newSingleThreadExecutor();

        edtUsuario = findViewById(R.id.edtUsuario);
        edtClave = findViewById(R.id.edtClave);
        edtClaveAdmin = findViewById(R.id.edtClaveAdmin);
        btnLogin = findViewById(R.id.btnLogin);
        btnRegistrarUsuario = findViewById(R.id.btnRegistrarUsuario);
        btnBiometrico = findViewById(R.id.btnBiometrico);
        btnRegistrarRostro = findViewById(R.id.btnRegistrarRostro);
        txtMensajeLogin = findViewById(R.id.txtMensajeLogin);
        previewCamara = findViewById(R.id.previewCamara);

        btnLogin.setOnClickListener(v -> iniciarSesion());
        btnRegistrarUsuario.setOnClickListener(v -> registrarUsuario());

        btnBiometrico.setOnClickListener(v -> {
            modoRegistroFacial = false;
            verificarPermisosYCamara();
        });

        btnRegistrarRostro.setOnClickListener(v -> {
            String user = edtUsuario.getText().toString().trim();
            String claveAdmin = edtClaveAdmin.getText().toString().trim();

            if (user.isEmpty()) {
                txtMensajeLogin.setTextColor(Color.RED);
                txtMensajeLogin.setText("Escriba el correo del usuario a asociar");
                return;
            }
            if (!claveAdmin.equals(CLAVE_MAESTRA_ADMIN)) {
                txtMensajeLogin.setTextColor(Color.RED);
                txtMensajeLogin.setText("Clave de administrador incorrecta");
                return;
            }

            usuarioParaRegistrarRostro = user;
            modoRegistroFacial = true;
            verificarPermisosYCamara();
        });
    }

    /**
     * Comprueba si existe una sesión activa en FirebaseAuth al iniciar la actividad
     * para redirigir directamente a MainActivity sin volver a solicitar credenciales.
     */
    @Override
    protected void onStart() {
        super.onStart();
        FirebaseUser currentUser = mAuth.getCurrentUser();
        if (currentUser != null && currentUser.getEmail() != null) {
            accederSistema(currentUser.getEmail());
        }
    }

    /**
     * Comprueba si el permiso de cámara está concedido o lo solicita en tiempo de ejecución.
     */
    private void verificarPermisosYCamara() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            iniciarCamaraFacial();
        } else {
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.CAMERA}, CODIGO_PERMISO_CAMARA);
        }
    }

    /**
     * Inicializa el flujo de cámara frontal con CameraX y enlaza el analizador de fotogramas
     * con Google ML Kit para extraer puntos clave faciales sin almacenar archivos en disco.
     */
    private void iniciarCamaraFacial() {
        previewCamara.setVisibility(View.VISIBLE);
        procesoCompletado = false;
        txtMensajeLogin.setTextColor(Color.parseColor("#1E88E5"));
        txtMensajeLogin.setText(modoRegistroFacial ? "Encuadre el rostro del nuevo usuario..." : "Mirando a la cámara para identificar...");

        ListenableFuture<ProcessCameraProvider> cameraProviderFuture = ProcessCameraProvider.getInstance(this);

        cameraProviderFuture.addListener(() -> {
            try {
                cameraProvider = cameraProviderFuture.get();

                Preview preview = new Preview.Builder().build();
                preview.setSurfaceProvider(previewCamara.getSurfaceProvider());

                FaceDetectorOptions options = new FaceDetectorOptions.Builder()
                        .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
                        .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
                        .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                        .build();
                FaceDetector detector = FaceDetection.getClient(options);

                ImageAnalysis imageAnalysis = new ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build();

                imageAnalysis.setAnalyzer(cameraExecutor, new ImageAnalysis.Analyzer() {
                    @Override
                    @OptIn(markerClass = ExperimentalGetImage.class)
                    public void analyze(@NonNull ImageProxy imageProxy) {
                        Image mediaImage = imageProxy.getImage();
                        if (mediaImage != null && !procesoCompletado) {
                            InputImage image = InputImage.fromMediaImage(mediaImage, imageProxy.getImageInfo().getRotationDegrees());

                            detector.process(image)
                                    .addOnSuccessListener(faces -> {
                                        if (!faces.isEmpty() && !procesoCompletado) {
                                            Face cara = faces.get(0);
                                            String vectorFacial = extraerVectorFacial(cara);

                                            if (vectorFacial != null) {
                                                procesoCompletado = true;
                                                runOnUiThread(() -> {
                                                    if (modoRegistroFacial) {
                                                        guardarRostroEnBD(usuarioParaRegistrarRostro, vectorFacial);
                                                    } else {
                                                        identificarYAcceder(vectorFacial);
                                                    }
                                                    apagarCamara();
                                                });
                                            }
                                        }
                                    })
                                    .addOnCompleteListener(task -> imageProxy.close());
                        } else {
                            imageProxy.close();
                        }
                    }
                });

                CameraSelector cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA;
                cameraProvider.unbindAll();
                cameraProvider.bindToLifecycle(this, cameraSelector, preview, imageAnalysis);

            } catch (ExecutionException | InterruptedException e) {
                e.printStackTrace();
            }
        }, ContextCompat.getMainExecutor(this));
    }

    /**
     * Calcula un vector normalizado de 8 coordenadas a partir de los rasgos clave del rostro
     * (ojos, nariz y boca) relativos a su caja delimitadora.
     *
     * @param face Objeto Face detectado por ML Kit.
     * @return Cadena separada por comas con las coordenadas normalizadas, o null si faltan rasgos.
     */
    private String extraerVectorFacial(Face face) {
        Rect bounds = face.getBoundingBox();
        float width = Math.max(1f, (float) bounds.width());
        float height = Math.max(1f, (float) bounds.height());

        FaceLandmark ojoIzq = face.getLandmark(FaceLandmark.LEFT_EYE);
        FaceLandmark ojoDer = face.getLandmark(FaceLandmark.RIGHT_EYE);
        FaceLandmark nariz = face.getLandmark(FaceLandmark.NOSE_BASE);
        FaceLandmark boca = face.getLandmark(FaceLandmark.MOUTH_BOTTOM);

        if (ojoIzq == null || ojoDer == null || nariz == null || boca == null) {
            return null;
        }

        float x1 = (ojoIzq.getPosition().x - bounds.left) / width;
        float y1 = (ojoIzq.getPosition().y - bounds.top) / height;

        float x2 = (ojoDer.getPosition().x - bounds.left) / width;
        float y2 = (ojoDer.getPosition().y - bounds.top) / height;

        float x3 = (nariz.getPosition().x - bounds.left) / width;
        float y3 = (nariz.getPosition().y - bounds.top) / height;

        float x4 = (boca.getPosition().x - bounds.left) / width;
        float y4 = (boca.getPosition().y - bounds.top) / height;

        return x1 + "," + y1 + "," + x2 + "," + y2 + "," + x3 + "," + y3 + "," + x4 + "," + y4;
    }

    /**
     * Actualiza de forma parametrizada el vector biométrico facial asociado a un usuario en SQLite.
     *
     * @param usuario      Correo del operario registrado previamente.
     * @param vectorFacial Descriptor facial serializado en texto.
     */
    private void guardarRostroEnBD(String usuario, String vectorFacial) {
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(UsuarioEntry.COLUMN_FACE_DATA, vectorFacial);

        int filas = db.update(UsuarioEntry.TABLE_NAME, values, UsuarioEntry.COLUMN_USERNAME + " = ?", new String[]{usuario});
        db.close();

        if (filas > 0) {
            txtMensajeLogin.setTextColor(Color.parseColor("#4CAF50"));
            txtMensajeLogin.setText("¡Rostro asociado con éxito a: " + usuario + "!");
            Toast.makeText(this, "Rostro guardado en SQLite", Toast.LENGTH_SHORT).show();
            edtClaveAdmin.setText("");
        } else {
            txtMensajeLogin.setTextColor(Color.RED);
            txtMensajeLogin.setText("El usuario " + usuario + " no existe. Regístrelo en el paso 1.");
        }
    }

    /**
     * Compara el vector facial capturado contra los registros almacenados en SQLite mediante
     * distancia euclidiana, inicia sesión en FirebaseAuth si corresponde y concede acceso.
     *
     * @param vectorActualStr Vector facial capturado en tiempo real.
     */
    private void identificarYAcceder(String vectorActualStr) {
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        Cursor cursor = null;
        String usuarioIdentificado = null;
        String passIdentificada = null;
        double menorDistancia = Double.MAX_VALUE;
        double UMBRAL_TOLERANCIA = 0.22;
        int totalRostrosRegistrados = 0;

        float[] vActual = parsearVector(vectorActualStr);

        try {
            String query = "SELECT " + UsuarioEntry.COLUMN_USERNAME + ", " + UsuarioEntry.COLUMN_PASSWORD + ", " + UsuarioEntry.COLUMN_FACE_DATA +
                    " FROM " + UsuarioEntry.TABLE_NAME +
                    " WHERE " + UsuarioEntry.COLUMN_FACE_DATA + " IS NOT NULL AND " +
                    UsuarioEntry.COLUMN_FACE_DATA + " != ''";

            cursor = db.rawQuery(query, null);

            while (cursor.moveToNext()) {
                String usuario = cursor.getString(cursor.getColumnIndexOrThrow(UsuarioEntry.COLUMN_USERNAME));
                String pass = cursor.getString(cursor.getColumnIndexOrThrow(UsuarioEntry.COLUMN_PASSWORD));
                String faceData = cursor.getString(cursor.getColumnIndexOrThrow(UsuarioEntry.COLUMN_FACE_DATA));

                if (faceData != null && faceData.trim().length() > 5) {
                    totalRostrosRegistrados++;
                    float[] vGuardado = parsearVector(faceData);
                    double dist = calcularDistanciaEuclidiana(vActual, vGuardado);

                    if (dist < menorDistancia) {
                        menorDistancia = dist;
                        usuarioIdentificado = usuario;
                        passIdentificada = pass;
                    }
                }
            }
        } finally {
            if (cursor != null) cursor.close();
            db.close();
        }

        if (totalRostrosRegistrados == 0) {
            txtMensajeLogin.setTextColor(Color.RED);
            txtMensajeLogin.setText("No hay rostros registrados. Solicite al Admin que registre uno.");
            Toast.makeText(this, "Base de datos sin registros faciales", Toast.LENGTH_LONG).show();
            return;
        }

        if (usuarioIdentificado == null || menorDistancia > UMBRAL_TOLERANCIA) {
            txtMensajeLogin.setTextColor(Color.RED);
            txtMensajeLogin.setText("Rostro no coincide con ningún operario");
            Toast.makeText(this, "Acceso Denegado: Rostro no reconocido", Toast.LENGTH_SHORT).show();
            return;
        }

        Toast.makeText(this, "¡Bienvenido/a " + usuarioIdentificado + "!", Toast.LENGTH_SHORT).show();
        final String finalUser = usuarioIdentificado;
        if (finalUser.contains("@") && passIdentificada != null) {
            mAuth.signInWithEmailAndPassword(finalUser, passIdentificada)
                    .addOnCompleteListener(task -> accederSistema(finalUser));
        } else {
            accederSistema(finalUser);
        }
    }

    /**
     * Convierte una cadena serializada de coordenadas separadas por comas en un arreglo flotante.
     *
     * @param str Cadena numérica separada por comas.
     * @return Arreglo de valores float correspondiente al vector facial.
     * @throws NumberFormatException Si alguno de los segmentos no puede convertirse a float.
     */
    private float[] parsearVector(String str) throws NumberFormatException {
        String[] partes = str.split(",");
        float[] v = new float[partes.length];
        for (int i = 0; i < partes.length; i++) {
            v[i] = Float.parseFloat(partes[i]);
        }
        return v;
    }

    /**
     * Calcula la distancia euclidiana entre dos vectores de características faciales.
     *
     * @param v1 Vector facial capturado actualmente.
     * @param v2 Vector facial almacenado en base de datos.
     * @return Distancia escalar entre ambos vectores (menor valor indica mayor similitud).
     */
    private double calcularDistanciaEuclidiana(float[] v1, float[] v2) {
        double suma = 0;
        for (int i = 0; i < Math.min(v1.length, v2.length); i++) {
            double dif = v1[i] - v2[i];
            suma += dif * dif;
        }
        return Math.sqrt(suma);
    }

    /**
     * Desvincula los casos de uso de CameraX y oculta la vista previa de la cámara.
     */
    private void apagarCamara() {
        if (cameraProvider != null) {
            cameraProvider.unbindAll();
        }
        if (previewCamara != null) {
            previewCamara.setVisibility(View.GONE);
        }
    }

    /**
     * Autentica las credenciales ingresadas mediante Firebase Authentication (correo y contraseña)
     * con respaldo automático contra SQLite si no hay conectividad.
     */
    private void iniciarSesion() {
        String email = edtUsuario.getText().toString().trim();
        String pass = edtClave.getText().toString().trim();

        if (email.isEmpty() || pass.isEmpty()) {
            txtMensajeLogin.setTextColor(Color.RED);
            txtMensajeLogin.setText("Complete correo y contraseña");
            return;
        }

        txtMensajeLogin.setTextColor(Color.parseColor("#1976D2"));
        txtMensajeLogin.setText("Iniciando sesión en Firebase...");

        mAuth.signInWithEmailAndPassword(email, pass)
                .addOnSuccessListener(authResult -> {
                    FirebaseUser user = mAuth.getCurrentUser();
                    String nombre = (user != null && user.getEmail() != null) ? user.getEmail() : email;
                    Toast.makeText(this, "Sesión Cloud iniciada", Toast.LENGTH_SHORT).show();
                    accederSistema(nombre);
                })
                .addOnFailureListener(e -> {
                    if (validarLoginOffline(email, pass)) {
                        Toast.makeText(this, "Acceso Offline SQLite", Toast.LENGTH_SHORT).show();
                        accederSistema(email);
                    } else {
                        txtMensajeLogin.setTextColor(Color.RED);
                        txtMensajeLogin.setText("Error de acceso: " + e.getMessage());
                    }
                });
    }

    /**
     * Verifica credenciales en SQLite cuando el dispositivo opera sin conexión a internet.
     *
     * @param user Correo o nombre de usuario.
     * @param pass Contraseña ingresada.
     * @return true si las credenciales coinciden localmente; false en caso contrario.
     */
    private boolean validarLoginOffline(String user, String pass) {
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        Cursor cursor = null;
        try {
            String selection = UsuarioEntry.COLUMN_USERNAME + " = ? AND " + UsuarioEntry.COLUMN_PASSWORD + " = ?";
            cursor = db.query(UsuarioEntry.TABLE_NAME, null, selection, new String[]{user, pass}, null, null, null);
            return cursor.moveToFirst();
        } finally {
            if (cursor != null) cursor.close();
            db.close();
        }
    }

    /**
     * Registra un nuevo operario en Firebase Authentication y guarda su respaldo en SQLite
     * previa verificación de la clave maestra de administrador.
     */
    private void registrarUsuario() {
        String nuevoEmail = edtUsuario.getText().toString().trim();
        String nuevaPass = edtClave.getText().toString().trim();
        String claveAdmin = edtClaveAdmin.getText().toString().trim();

        if (nuevoEmail.isEmpty() || nuevaPass.length() < 6) {
            txtMensajeLogin.setTextColor(Color.RED);
            txtMensajeLogin.setText("Ingrese un correo válido y contraseña de al menos 6 caracteres");
            return;
        }

        if (!claveAdmin.equals(CLAVE_MAESTRA_ADMIN)) {
            txtMensajeLogin.setTextColor(Color.RED);
            txtMensajeLogin.setText("Clave de administrador incorrecta");
            return;
        }

        txtMensajeLogin.setTextColor(Color.parseColor("#1976D2"));
        txtMensajeLogin.setText("Registrando en Firebase Auth...");

        mAuth.createUserWithEmailAndPassword(nuevoEmail, nuevaPass)
                .addOnCompleteListener(task -> {
                    if (task.isSuccessful()) {
                        guardarUsuarioLocalSQLite(nuevoEmail, nuevaPass);
                        FirebaseUser user = mAuth.getCurrentUser();
                        String uid = (user != null) ? user.getUid() : "";
                        txtMensajeLogin.setTextColor(Color.parseColor("#4CAF50"));
                        txtMensajeLogin.setText("¡Registro OK (" + uid.substring(0, Math.min(6, uid.length())) + ")! Ahora asocie su rostro.");
                        edtClaveAdmin.setText("");
                    } else {
                        String msg = (task.getException() != null) ? task.getException().getMessage() : "Error al registrar";
                        txtMensajeLogin.setTextColor(Color.RED);
                        txtMensajeLogin.setText("Fallo: " + msg);
                    }
                });
    }

    /**
     * Almacena el operario en SQLite para soportar reconocimiento facial y respaldo offline.
     *
     * @param email Correo electrónico registrado.
     * @param pass  Contraseña asociada.
     */
    private void guardarUsuarioLocalSQLite(String email, String pass) {
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        try {
            ContentValues values = new ContentValues();
            values.put(UsuarioEntry.COLUMN_USERNAME, email);
            values.put(UsuarioEntry.COLUMN_PASSWORD, pass);
            db.insertWithOnConflict(UsuarioEntry.TABLE_NAME, null, values, SQLiteDatabase.CONFLICT_IGNORE);
        } finally {
            db.close();
        }
    }

    /**
     * Inicia MainActivity transfiriendo el correo del operario autenticado mediante Intent Extra.
     *
     * @param nombreUsuario Identificador del usuario que inicia turno.
     */
    private void accederSistema(String nombreUsuario) {
        apagarCamara();
        Intent intent = new Intent(LoginActivity.this, MainActivity.class);
        intent.putExtra("USUARIO_ACTUAL", nombreUsuario);
        startActivity(intent);
        finish();
    }

    /**
     * Procesa la respuesta del usuario ante la solicitud de permisos de cámara.
     *
     * @param requestCode  Código identificador de la solicitud de permiso.
     * @param permissions  Arreglo de permisos solicitados.
     * @param grantResults Resultados de concesión correspondientes.
     */
    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == CODIGO_PERMISO_CAMARA && grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            iniciarCamaraFacial();
        } else {
            Toast.makeText(this, "Permiso de cámara necesario para reconocimiento facial", Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * Detiene la cámara, apaga el ejecutor de análisis facial y cierra la base de datos al destruir la vista.
     */
    @Override
    protected void onDestroy() {
        apagarCamara();
        if (cameraExecutor != null) {
            cameraExecutor.shutdown();
        }
        if (dbHelper != null) {
            dbHelper.close();
        }
        super.onDestroy();
    }
}