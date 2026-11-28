package com.example.controlbodega.model;

public class ProductoCloud {
    private String id;
    private String nombre;
    private int stock;
    private String ultimoMovimiento;
    private String usuarioResponsable;
    private String fotoUrl;

    public ProductoCloud() {
    }

    public ProductoCloud(String id, String nombre, int stock, String ultimoMovimiento, String usuarioResponsable, String fotoUrl) {
        this.id = id;
        this.nombre = nombre;
        this.stock = stock;
        this.ultimoMovimiento = ultimoMovimiento;
        this.usuarioResponsable = usuarioResponsable;
        this.fotoUrl = fotoUrl;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getNombre() { return nombre; }
    public void setNombre(String nombre) { this.nombre = nombre; }

    public int getStock() { return stock; }
    public void setStock(int stock) { this.stock = stock; }

    public String getUltimoMovimiento() { return ultimoMovimiento; }
    public void setUltimoMovimiento(String ultimoMovimiento) { this.ultimoMovimiento = ultimoMovimiento; }

    public String getUsuarioResponsable() { return usuarioResponsable; }
    public void setUsuarioResponsable(String usuarioResponsable) { this.usuarioResponsable = usuarioResponsable; }

    public String getFotoUrl() { return fotoUrl; }
    public void setFotoUrl(String fotoUrl) { this.fotoUrl = fotoUrl; }
}