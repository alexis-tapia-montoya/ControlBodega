package com.example.controlbodega.model;

public class MovimientoCloud {
    private String id;
    private String producto;
    private String tipo;
    private int cantidad;
    private String usuario;
    private long timestamp;
    private String evidenciaUrl;

    public MovimientoCloud() {
    }

    public MovimientoCloud(String id, String producto, String tipo, int cantidad, String usuario, long timestamp, String evidenciaUrl) {
        this.id = id;
        this.producto = producto;
        this.tipo = tipo;
        this.cantidad = cantidad;
        this.usuario = usuario;
        this.timestamp = timestamp;
        this.evidenciaUrl = evidenciaUrl;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getProducto() { return producto; }
    public void setProducto(String producto) { this.producto = producto; }

    public String getTipo() { return tipo; }
    public void setTipo(String tipo) { this.tipo = tipo; }

    public int getCantidad() { return cantidad; }
    public void setCantidad(int cantidad) { this.cantidad = cantidad; }

    public String getUsuario() { return usuario; }
    public void setUsuario(String usuario) { this.usuario = usuario; }

    public long getTimestamp() { return timestamp; }
    public void setTimestamp(long timestamp) { this.timestamp = timestamp; }

    public String getEvidenciaUrl() { return evidenciaUrl; }
    public void setEvidenciaUrl(String evidenciaUrl) { this.evidenciaUrl = evidenciaUrl; }
}