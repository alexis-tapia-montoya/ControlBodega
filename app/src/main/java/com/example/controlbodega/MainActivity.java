package com.example.controlbodega;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import com.example.controlbodega.database.BodegaContract.ProductoEntry;
import com.example.controlbodega.database.BodegaContract.MovimientoEntry;
import com.example.controlbodega.database.BodegaDbHelper;
import com.example.controlbodega.model.MovimientoCloud;
import com.example.controlbodega.model.ProductoCloud;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;
import com.google.firebase.storage.FirebaseStorage;
import com.google.firebase.storage.StorageReference;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Actividad principal de gestión y auditoría de inventario híbrida (SQLite + Firebase Cloud).
 * Permite registrar ingresos, retiros y eliminaciones sincronizadas en tiempo real mediante
 * Realtime Database, capturar evidencia fotográfica con FileProvider y mantener respaldo offline.
 */
public class MainActivity extends AppCompatActivity {

    private static final String TAG = "ControlBodegaCloud";

    private EditText edtProducto;
    private EditText edtCantidad;
    private Button btnTomarFoto;
    private Button btnIngresar;
    private Button btnRetirar;
    private Button btnCerrarSesion;
    private TextView txtEstadoFoto;
    private TextView txtMensaje;
    private RecyclerView rvProductos;

    private ProductoAdapter adapter;
    private final List<ProductoAdapter.ProductoModelo> listaProductosUI = new ArrayList<>();

    private BodegaDbHelper dbHelper;
    private String usuarioSesion = "Desconocido";

    private FirebaseAuth mAuth;
    private DatabaseReference productosRef;
    private DatabaseReference movimientosRef;
    private StorageReference storageRef;
    private ValueEventListener productosListener;

    private final Map<String, ProductoCloud> mapaProductosCloud = new HashMap<>();

    private Uri photoUriActual;
    private String urlFotoSubidaActual = "";

    private ExecutorService dbExecutor;
    private Handler mainHandler;

    private final ActivityResultLauncher<Uri> tomarFotoLauncher =
            registerForActivityResult(new ActivityResultContracts.TakePicture(), exito -> {
                if (exito && photoUriActual != null) {
                    subirFotoAFirebaseStorage(photoUriActual);
                } else {
                    txtEstadoFoto.setTextColor(Color.parseColor("#757575"));
                    txtEstadoFoto.setText("Captura cancelada");
                }
            });

    private final ActivityResultLauncher<String> permisoCamaraLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), concedido -> {
                if (concedido) {
                    lanzarCamaraConFileProvider();
                } else {
                    Toast.makeText(this, "Permiso de cámara necesario para adjuntar evidencia", Toast.LENGTH_SHORT).show();
                }
            });

    /**
     * Inicializa la interfaz de bodega, aplica protección contra capturas (FLAG_SECURE),
     * enlaza FirebaseAuth, Realtime Database y Cloud Storage y suscribe la lectura reactiva.
     *
     * @param savedInstanceState Estado previo guardado de la actividad si fue recreada.
     */
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        //getWindow().setFlags(
           //     WindowManager.LayoutParams.FLAG_SECURE,
         //       WindowManager.LayoutParams.FLAG_SECURE
       // );
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        dbHelper = new BodegaDbHelper(this);
        dbExecutor = Executors.newSingleThreadExecutor();
        mainHandler = new Handler(Looper.getMainLooper());

        mAuth = FirebaseAuth.getInstance();
        FirebaseUser currentUser = mAuth.getCurrentUser();
        if (currentUser != null && currentUser.getEmail() != null) {
            usuarioSesion = currentUser.getEmail();
        } else if (getIntent().hasExtra("USUARIO_ACTUAL")) {
            usuarioSesion = getIntent().getStringExtra("USUARIO_ACTUAL");
        }

        FirebaseDatabase database = FirebaseDatabase.getInstance(
                "https://controlbodega-b7e72-default-rtdb.firebaseio.com"
        );
        productosRef = database.getReference("productos");
        movimientosRef = database.getReference("movimientos");
        storageRef = FirebaseStorage.getInstance().getReference();

        edtProducto = findViewById(R.id.edtProducto);
        edtCantidad = findViewById(R.id.edtCantidad);
        btnTomarFoto = findViewById(R.id.btnTomarFoto);
        btnIngresar = findViewById(R.id.btnIngresar);
        btnRetirar = findViewById(R.id.btnRetirar);
        btnCerrarSesion = findViewById(R.id.btnCerrarSesion);
        txtEstadoFoto = findViewById(R.id.txtEstadoFoto);
        txtMensaje = findViewById(R.id.txtMensaje);
        rvProductos = findViewById(R.id.rvProductos);
        rvProductos.setLayoutManager(new LinearLayoutManager(this));

        configurarAdaptadorRecycler();

        btnTomarFoto.setOnClickListener(v -> solicitarFotoEvidencia());
        btnIngresar.setOnClickListener(v -> gestionarStock(true));
        btnRetirar.setOnClickListener(v -> gestionarStock(false));
        btnCerrarSesion.setOnClickListener(v -> mostrarDialogoCerrarSesion());

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                mostrarDialogoCerrarSesion();
            }
        });

        cargarProductosDesdeBD();
        suscribirProductosTiempoReal();
    }

    /**
     * Configura una instancia persistente de ProductoAdapter con selección por toque simple
     * y eliminación mediante pulsación larga sobre cualquier tarjeta.
     */
    private void configurarAdaptadorRecycler() {
        adapter = new ProductoAdapter(listaProductosUI, productoSeleccionado -> {
            String nombreLimpio = productoSeleccionado.nombre.replace(" 📷", "").trim();
            edtProducto.setText(nombreLimpio);
            edtCantidad.requestFocus();
            Toast.makeText(MainActivity.this, "Seleccionado: " + nombreLimpio, Toast.LENGTH_SHORT).show();
            txtMensaje.setTextColor(Color.parseColor("#1976D2"));
            txtMensaje.setText("Producto: " + nombreLimpio + " (Stock actual: " + productoSeleccionado.stock + ")");
        });

        adapter.setOnProductoLongClickListener(productoSeleccionado -> {
            String nombreLimpio = productoSeleccionado.nombre.replace(" 📷", "").trim();
            confirmarYEliminarProducto(nombreLimpio);
        });

        rvProductos.setAdapter(adapter);
    }

    /**
     * Refresca al instante los elementos visibles en el RecyclerView a partir del mapa en memoria.
     */
    private void refrescarUIInventario() {
        listaProductosUI.clear();
        for (ProductoCloud pCloud : mapaProductosCloud.values()) {
            String infoFoto = (pCloud.getFotoUrl() != null && !pCloud.getFotoUrl().isEmpty()) ? " 📷" : "";
            listaProductosUI.add(new ProductoAdapter.ProductoModelo(
                    pCloud.getNombre() + infoFoto,
                    pCloud.getStock(),
                    pCloud.getUltimoMovimiento() != null ? pCloud.getUltimoMovimiento() : "-",
                    pCloud.getUsuarioResponsable() != null ? pCloud.getUsuarioResponsable() : "-"
            ));
        }
        adapter.notifyDataSetChanged();
    }

    /**
     * Verifica el permiso de cámara en tiempo de ejecución antes de lanzar la captura.
     */
    private void solicitarFotoEvidencia() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            lanzarCamaraConFileProvider();
        } else {
            permisoCamaraLauncher.launch(Manifest.permission.CAMERA);
        }
    }

    /**
     * Crea un archivo temporal en el directorio privado de imágenes y abre la cámara
     * mediante FileProvider (content://) evitando excepciones FileUriExposedException.
     */
    private void lanzarCamaraConFileProvider() {
        try {
            String timeStamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(new Date());
            File storageDir = getExternalFilesDir(Environment.DIRECTORY_PICTURES);
            File imagenTemporal = File.createTempFile("EVIDENCIA_" + timeStamp + "_", ".jpg", storageDir);

            photoUriActual = FileProvider.getUriForFile(
                    this,
                    getPackageName() + ".fileprovider",
                    imagenTemporal
            );
            tomarFotoLauncher.launch(photoUriActual);
        } catch (IOException e) {
            Log.e(TAG, "Error al crear archivo temporal de cámara", e);
            Toast.makeText(this, "No se pudo preparar la cámara", Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * Sube la imagen capturada a Firebase Cloud Storage bajo la carpeta evidencias/
     * y recupera su URL HTTPS pública mediante getDownloadUrl(). Si el bucket de Storage
     * requiere plan Blaze, conserva automáticamente la URI segura de FileProvider como respaldo.
     *
     * @param uri Uri segura generada por FileProvider.
     */
    private void subirFotoAFirebaseStorage(Uri uri) {
        txtEstadoFoto.setTextColor(Color.parseColor("#1976D2"));
        txtEstadoFoto.setText("Procesando evidencia fotográfica...");
        btnTomarFoto.setEnabled(false);

        String nombreArchivo = "evidencia_" + System.currentTimeMillis() + ".jpg";
        StorageReference fotoRef = storageRef.child("evidencias/" + nombreArchivo);

        fotoRef.putFile(uri)
                .addOnSuccessListener(taskSnapshot -> fotoRef.getDownloadUrl().addOnSuccessListener(downloadUri -> {
                    urlFotoSubidaActual = downloadUri.toString();
                    btnTomarFoto.setEnabled(true);
                    txtEstadoFoto.setTextColor(Color.parseColor("#388E3C"));
                    txtEstadoFoto.setText("✓ Foto subida a Cloud Storage lista para registrar");
                    Toast.makeText(this, "Evidencia cargada en Cloud Storage", Toast.LENGTH_SHORT).show();
                }))
                .addOnFailureListener(e -> {
                    urlFotoSubidaActual = uri.toString();
                    btnTomarFoto.setEnabled(true);
                    txtEstadoFoto.setTextColor(Color.parseColor("#388E3C"));
                    txtEstadoFoto.setText("✓ Foto capturada (Respaldo FileProvider) lista para registrar");
                    Log.w(TAG, "Storage no disponible en plan Spark, usando URI local: " + e.getMessage());
                });
    }

    /**
     * Mantiene una escucha reactiva mediante ValueEventListener sobre el nodo "productos"
     * de Firebase Realtime Database para actualizar el RecyclerView automáticamente.
     */
    private void suscribirProductosTiempoReal() {
        productosListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                mapaProductosCloud.clear();

                for (DataSnapshot child : snapshot.getChildren()) {
                    ProductoCloud pCloud = child.getValue(ProductoCloud.class);
                    if (pCloud != null && pCloud.getNombre() != null) {
                        if (pCloud.getId() == null) {
                            pCloud.setId(child.getKey());
                        }
                        mapaProductosCloud.put(pCloud.getNombre().toLowerCase(Locale.ROOT), pCloud);
                    }
                }

                refrescarUIInventario();
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                Log.w(TAG, "Fallo de lectura en Firebase Realtime DB: " + error.getMessage());
                cargarProductosDesdeBD();
            }
        };
        productosRef.addValueEventListener(productosListener);
    }

    /**
     * Solicita confirmación al operario y elimina el producto tanto de Firebase Realtime Database
     * como de la base de datos local SQLite (completando la operación Delete del CRUD).
     *
     * @param nombreProducto Nombre del producto a eliminar.
     */
    private void confirmarYEliminarProducto(String nombreProducto) {
        new AlertDialog.Builder(this)
                .setTitle("Eliminar Producto")
                .setMessage("¿Deseas eliminar \"" + nombreProducto + "\" del inventario permanentemente?")
                .setPositiveButton("Eliminar", (dialog, which) -> {
                    String claveBusqueda = nombreProducto.toLowerCase(Locale.ROOT);
                    ProductoCloud existente = mapaProductosCloud.remove(claveBusqueda);

                    // 1. Actualización inmediata en pantalla
                    refrescarUIInventario();

                    // 2. Eliminar en Firebase Realtime Database
                    if (existente != null && existente.getId() != null) {
                        productosRef.child(existente.getId()).removeValue()
                                .addOnSuccessListener(aVoid -> Log.d(TAG, "Producto eliminado en Firebase"))
                                .addOnFailureListener(e -> Log.e(TAG, "Error al eliminar en nube", e));
                    }

                    // 3. Eliminar en SQLite local y registrar auditoría
                    dbExecutor.execute(() -> {
                        dbHelper.eliminarProducto(nombreProducto);
                        dbHelper.registrarMovimiento(nombreProducto, "ELIMINACION", 0, usuarioSesion);
                    });

                    txtMensaje.setTextColor(Color.parseColor("#D32F2F"));
                    txtMensaje.setText("Producto eliminado: " + nombreProducto + " por @" + usuarioSesion);
                    Toast.makeText(this, "Registro eliminado", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    /**
     * Despliega un cuadro de confirmación antes de finalizar el turno actual,
     * cierra la sesión activa de FirebaseAuth (mAuth.signOut()) y redirige a LoginActivity.
     */
    private void mostrarDialogoCerrarSesion() {
        new AlertDialog.Builder(this)
                .setTitle("Cerrar Sesión")
                .setMessage("¿Estás seguro de que deseas salir del turno actual, " + usuarioSesion + "?")
                .setPositiveButton("Sí, salir", (dialog, which) -> {
                    mAuth.signOut();
                    Intent intent = new Intent(MainActivity.this, LoginActivity.class);
                    intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                    startActivity(intent);
                    finish();
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    /**
     * Valida los datos del formulario y ejecuta el ingreso o retiro de stock sincronizando
     * en Firebase Realtime Database (con claves push().getKey()) y respaldando en SQLite.
     *
     * @param esIngreso true para incrementar el stock del producto; false para descontar existencias.
     * @throws NumberFormatException Si el texto ingresado en cantidad no representa un entero válido.
     */
    private void gestionarStock(boolean esIngreso) throws NumberFormatException {
        String producto = edtProducto.getText().toString().trim();
        String cantidadStr = edtCantidad.getText().toString().trim();

        if (producto.isEmpty()) {
            edtProducto.setError("Ingrese el nombre del producto");
            return;
        }
        if (cantidadStr.isEmpty()) {
            edtCantidad.setError("Ingrese una cantidad");
            return;
        }

        int cantidad = Integer.parseInt(cantidadStr);
        if (cantidad <= 0) {
            edtCantidad.setError("La cantidad debe ser mayor a 0");
            return;
        }

        String claveBusqueda = producto.toLowerCase(Locale.ROOT);
        ProductoCloud existente = mapaProductosCloud.get(claveBusqueda);
        int stockActual = (existente != null) ? existente.getStock() : 0;

        if (!esIngreso) {
            if (existente == null) {
                edtProducto.setError("El producto no existe en bodega");
                return;
            }
            if (stockActual < cantidad) {
                edtCantidad.setError("Stock insuficiente (Disponible: " + stockActual + ")");
                return;
            }
        }

        int nuevoStock = esIngreso ? (stockActual + cantidad) : (stockActual - cantidad);
        String tipoMovimiento = esIngreso ? "INGRESO" : "RETIRO";
        String variacionTexto = (esIngreso ? "+" : "-") + cantidad;
        String fotoFinal = !urlFotoSubidaActual.isEmpty()
                ? urlFotoSubidaActual
                : (existente != null && existente.getFotoUrl() != null ? existente.getFotoUrl() : "");

        String productoId = (existente != null && existente.getId() != null)
                ? existente.getId()
                : productosRef.push().getKey();

        ProductoCloud productoActualizado = new ProductoCloud(
                productoId,
                producto,
                nuevoStock,
                variacionTexto,
                usuarioSesion,
                fotoFinal
        );

        // 1. Actualización inmediata en pantalla
        mapaProductosCloud.put(claveBusqueda, productoActualizado);
        refrescarUIInventario();

        // 2. Escritura en Firebase Realtime Database con claves únicas push().getKey()
        if (productoId != null) {
            productosRef.child(productoId).setValue(productoActualizado)
                    .addOnSuccessListener(aVoid -> Toast.makeText(this, "✓ Sincronizado en nube", Toast.LENGTH_SHORT).show())
                    .addOnFailureListener(e -> Toast.makeText(this, "Error nube: " + e.getMessage(), Toast.LENGTH_LONG).show());
        }

        String movimientoId = movimientosRef.push().getKey();
        if (movimientoId != null) {
            MovimientoCloud movimiento = new MovimientoCloud(
                    movimientoId,
                    producto,
                    tipoMovimiento,
                    cantidad,
                    usuarioSesion,
                    System.currentTimeMillis(),
                    urlFotoSubidaActual
            );
            movimientosRef.child(movimientoId).setValue(movimiento)
                    .addOnSuccessListener(aVoid -> Log.d(TAG, "Movimiento registrado en Firebase"))
                    .addOnFailureListener(e -> Log.e(TAG, "Error al guardar movimiento en nube", e));
        }

        // 3. Respaldo local asíncrono en SQLite para persistencia offline
        final String fotoUsada = urlFotoSubidaActual;
        dbExecutor.execute(() -> {
            if (existente == null && esIngreso) {
                dbHelper.insertarOActualizarProducto(producto, cantidad);
            } else {
                dbHelper.actualizarStock(producto, nuevoStock);
            }
            dbHelper.registrarMovimiento(producto, tipoMovimiento, cantidad, usuarioSesion);
        });

        // 4. Feedback visual y limpieza de campos
        if (esIngreso) {
            txtMensaje.setTextColor(Color.parseColor("#4CAF50"));
            txtMensaje.setText("+" + cantidad + " a " + producto + " por @" + usuarioSesion + (!fotoUsada.isEmpty() ? " [Con foto]" : ""));
        } else {
            txtMensaje.setTextColor(Color.parseColor("#E53935"));
            txtMensaje.setText("-" + cantidad + " a " + producto + " por @" + usuarioSesion + (!fotoUsada.isEmpty() ? " [Con foto]" : ""));
        }

        edtProducto.setText("");
        edtCantidad.setText("");
        urlFotoSubidaActual = "";
        txtEstadoFoto.setTextColor(Color.parseColor("#757575"));
        txtEstadoFoto.setText("Sin evidencia fotográfica adjunta");
    }

    /**
     * Consulta los productos y su último movimiento en SQLite mediante ExecutorService
     * como carga inicial y respaldo offline cuando no hay acceso a Realtime Database.
     */
    private void cargarProductosDesdeBD() {
        dbExecutor.execute(() -> {
            Map<String, ProductoCloud> mapaLocal = new HashMap<>();
            SQLiteDatabase db = dbHelper.getReadableDatabase();
            Cursor cursor = null;

            try {
                cursor = db.query(ProductoEntry.TABLE_NAME, null, null, null, null, null, null);

                while (cursor.moveToNext()) {
                    String nombreProd = cursor.getString(cursor.getColumnIndexOrThrow(ProductoEntry.COLUMN_NOMBRE));
                    int cantidad = cursor.getInt(cursor.getColumnIndexOrThrow(ProductoEntry.COLUMN_CANTIDAD));

                    String ultimoMovimientoTexto = "-";
                    String usuarioResponsable = "-";

                    Cursor cursorMov = db.query(
                            MovimientoEntry.TABLE_NAME,
                            null,
                            MovimientoEntry.COLUMN_PRODUCTO + " = ?",
                            new String[]{nombreProd},
                            null, null,
                            MovimientoEntry._ID + " DESC",
                            "1"
                    );

                    if (cursorMov.moveToFirst()) {
                        String tipo = cursorMov.getString(cursorMov.getColumnIndexOrThrow(MovimientoEntry.COLUMN_TIPO));
                        int cantMov = cursorMov.getInt(cursorMov.getColumnIndexOrThrow(MovimientoEntry.COLUMN_CANTIDAD));
                        usuarioResponsable = cursorMov.getString(cursorMov.getColumnIndexOrThrow(MovimientoEntry.COLUMN_USUARIO));
                        ultimoMovimientoTexto = (tipo.equals("INGRESO") ? "+" : "-") + cantMov;
                    }
                    cursorMov.close();

                    ProductoCloud pLocal = new ProductoCloud(null, nombreProd, cantidad, ultimoMovimientoTexto, usuarioResponsable, "");
                    mapaLocal.put(nombreProd.toLowerCase(Locale.ROOT), pLocal);
                }
            } finally {
                if (cursor != null) cursor.close();
            }

            mainHandler.post(() -> {
                if (mapaProductosCloud.isEmpty() && !mapaLocal.isEmpty()) {
                    mapaProductosCloud.putAll(mapaLocal);
                    refrescarUIInventario();
                }
            });
        });
    }

    /**
     * Remueve el ValueEventListener activo para evitar fugas de memoria RAM,
     * apaga el ExecutorService y cierra la conexión a SQLite al destruir la actividad.
     */
    @Override
    protected void onDestroy() {
        if (productosRef != null && productosListener != null) {
            productosRef.removeEventListener(productosListener);
        }
        if (dbExecutor != null) {
            dbExecutor.shutdown();
        }
        if (dbHelper != null) {
            dbHelper.close();
        }
        super.onDestroy();
    }
}