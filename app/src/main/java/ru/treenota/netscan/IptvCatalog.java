package ru.treenota.netscan;

/** Local schema hook for a future catalog. This build stores only user lists. */
final class IptvCatalog {
    static final int SCHEMA=1;
    enum Origin { USER, DOWNLOADED }
    static final class Record {
        final String id;
        final Origin origin;
        final int version;
        final String[] cities;
        Record(String id,Origin origin,int version,String[] cities){
            this.id=id;this.origin=origin==null?Origin.USER:origin;
            this.version=version;this.cities=cities==null?new String[0]:cities;
        }
    }
    static Record local(IptvList list){
        String city=list==null?"":list.city;
        return new Record(list==null?"":list.id,Origin.USER,SCHEMA,city.isEmpty()?new String[0]:new String[]{city});
    }
}
