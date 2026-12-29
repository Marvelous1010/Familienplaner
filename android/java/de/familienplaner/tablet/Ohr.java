package de.familienplaner.tablet;

import android.content.Intent;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.util.Log;

import org.json.JSONObject;

import java.util.ArrayList;

/** Zuhören: Eingebaute Seiten können das auf Android nicht selbst, die App nimmt dafür die Spracherkennung des Tablets. Alles hier läuft im Haupt-Faden. */
final class Ohr implements RecognitionListener {
  private final Bruecke br;
  private final Haupt a;
  private SpeechRecognizer r;
  private Intent auftrag;
  private boolean noch;                     // nach „beschäftigt“ genau ein zweiter Versuch

  Ohr(Bruecke br, Haupt a) { this.br = br; this.a = a; }

  static boolean da(Haupt a) { try { return SpeechRecognizer.isRecognitionAvailable(a); } catch (Exception e) { return false; } }

  void los(String sprache) {
    weg(); noch = true;
    auftrag = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_LANGUAGE, sprache).putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, sprache)
      .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true).putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1).putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, a.getPackageName());
    an();
  }

  private void an() { try { r = SpeechRecognizer.createSpeechRecognizer(a); r.setRecognitionListener(this); r.startListening(auftrag); } catch (Exception e) { Log.w(Ein.TAG, "Zuhören: " + e); weg(); sag("fehler", "service-not-allowed"); } }
  void fertig() { if (r != null) try { r.stopListening(); } catch (Exception e) { /* hört nicht mehr zu */ } }
  void weg() { SpeechRecognizer x = r; r = null; if (x != null) try { x.cancel(); x.destroy(); } catch (Exception e) { /* schon weg */ } }

  private void sag(String was, String text) { br.js("window.PlanerApp&&PlanerApp('ohr'," + JSONObject.quote(was) + "," + JSONObject.quote(text == null ? "" : text) + ")"); }
  private static String text(Bundle b) { ArrayList<String> l = b == null ? null : b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION); return l == null || l.isEmpty() || l.get(0) == null ? "" : l.get(0); }

  @Override public void onReadyForSpeech(Bundle b) { sag("an", ""); }
  @Override public void onPartialResults(Bundle b) { String t = text(b); if (!t.isEmpty()) sag("teil", t); }
  @Override public void onResults(Bundle b) { String t = text(b); weg(); if (t.isEmpty()) sag("fehler", "no-speech"); else sag("da", t); }
  @Override public void onError(int f) {
    if (r == null) return; weg(); Log.i(Ein.TAG, "Zuhören: Fehler " + f);
    if (f == SpeechRecognizer.ERROR_RECOGNIZER_BUSY && noch) { noch = false; a.rahmen.postDelayed(this::an, 400); return; }
    sag("fehler", f == SpeechRecognizer.ERROR_NO_MATCH || f == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ? "no-speech" : f == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ? "not-allowed" : f == SpeechRecognizer.ERROR_NETWORK || f == SpeechRecognizer.ERROR_NETWORK_TIMEOUT || f == SpeechRecognizer.ERROR_SERVER ? "network"
      : f == SpeechRecognizer.ERROR_AUDIO ? "audio-capture" : f == 12 || f == 13 ? "language-not-supported" : f == SpeechRecognizer.ERROR_CLIENT ? "aborted" : "service-not-allowed");
  }
  @Override public void onBeginningOfSpeech() { }
  @Override public void onRmsChanged(float v) { }
  @Override public void onBufferReceived(byte[] b) { }
  @Override public void onEndOfSpeech() { }
  @Override public void onEvent(int n, Bundle b) { }
}
