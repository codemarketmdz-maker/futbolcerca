package com.futbolcerca.app;

// Avisa a CodeMarket Testers qué días un tester usó la app.
import android.app.Activity;
import android.content.Context;
import android.net.Uri;
import java.net.HttpURLConnection;
import java.net.URL;

public class TesterPing {
  public static void registrar(Activity a) {
    Uri u = a.getIntent() == null ? null : a.getIntent().getData();
    if (u != null && "probartesters".equals(u.getScheme()) && u.getQueryParameter("k") != null)
      a.getSharedPreferences("tp", Context.MODE_PRIVATE).edit().putString("k", u.getQueryParameter("k")).apply();
    final String k = a.getSharedPreferences("tp", Context.MODE_PRIVATE).getString("k", null);
    if (k == null || !k.matches("[A-Za-z0-9]{10,40}")) return;
    new Thread(new Runnable() { public void run() {
      try {
        long dia = (System.currentTimeMillis() - 10800000L) / 86400000L;
        HttpURLConnection h = (HttpURLConnection) new URL("https://firestore.googleapis.com/v1/projects/testers-7d891/databases/(default)/documents/inscripciones/" + k + "/dias?documentId=" + dia + "&key=AIzaSyCDigVARE4Opc8zM0OMsgbN60jwcOo9DWI").openConnection();
        h.setRequestMethod("POST");
        h.setDoOutput(true);
        h.setRequestProperty("Content-Type", "application/json");
        h.getOutputStream().write("{\"fields\":{\"v\":{\"stringValue\":\"sdk\"}}}".getBytes("UTF-8"));
        h.getResponseCode();
        h.disconnect();
      } catch (Exception e) { }
    }}).start();
  }
}

