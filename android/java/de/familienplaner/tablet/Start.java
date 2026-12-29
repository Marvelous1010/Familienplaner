package de.familienplaner.tablet;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Nach dem Einschalten des Tablets, nach einer neuen Fassung und alle Viertelstunde: Der Dienst soll laufen. An der Wand geht nach dem Einschalten auch der Planer selbst wieder auf. */
public class Start extends BroadcastReceiver {
  @Override public void onReceive(Context c, Intent i) { Ein.wache(c, false, i != null && i.getAction() != null && !"nachsehen".equals(i.getAction())); }
}
