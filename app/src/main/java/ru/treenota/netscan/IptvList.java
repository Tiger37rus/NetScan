package ru.treenota.netscan;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Local playlist. Future catalog fields stay optional and are not sent anywhere. */
final class IptvList {
    static final int SCHEMA=1;
    final String id;
    String name,operator,country,region,city,comment;
    final List<IptvChannel> channels=new ArrayList<>();
    IptvList(String id,String name){
        this.id=id==null || id.isEmpty()?UUID.randomUUID().toString():id;
        this.name=name==null?"":name.trim();
        if(this.name.isEmpty() || this.name.length()>64)throw new IllegalArgumentException("Название списка от 1 до 64 символов");
        operator="";country="";region="";city="";comment="";
    }
    IptvChannel find(String key){
        for(IptvChannel channel:channels)if(channel.key().equals(key))return channel;
        return null;
    }
}
