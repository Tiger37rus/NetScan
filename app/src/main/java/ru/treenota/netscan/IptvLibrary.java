package ru.treenota.netscan;

import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;

/** Offline playlist storage. Lists are not uploaded. */
final class IptvLibrary {
    static final String PREFS="iptv_lists";
    static final String KEY="data";
    static IptvList load(SharedPreferences prefs){
        if(prefs==null)return IptvStore.merge(new ArrayList<>());
        List<IptvList> loaded=IptvStore.decode(prefs.getString(KEY,""));
        IptvList one=IptvStore.merge(loaded);
        if(loaded.size()!=1)save(prefs,one);
        return one;
    }
    static void save(SharedPreferences prefs,IptvList list){
        if(prefs==null)return;
        java.util.ArrayList<IptvList> lists=new java.util.ArrayList<>();
        lists.add(list==null?IptvStore.merge(null):list);
        prefs.edit().putString(KEY,IptvStore.encode(lists)).apply();
    }
}
