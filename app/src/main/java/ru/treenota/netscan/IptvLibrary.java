package ru.treenota.netscan;

import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;

/** Offline playlist storage. Lists are not uploaded. */
final class IptvLibrary {
    static final String PREFS="iptv_lists";
    static final String KEY="data";
    static List<IptvList> load(SharedPreferences prefs){
        if(prefs==null)return new ArrayList<>();
        return IptvStore.decode(prefs.getString(KEY,""));
    }
    static void save(SharedPreferences prefs,List<IptvList> lists){
        if(prefs==null)return;
        prefs.edit().putString(KEY,IptvStore.encode(lists)).apply();
    }
}
