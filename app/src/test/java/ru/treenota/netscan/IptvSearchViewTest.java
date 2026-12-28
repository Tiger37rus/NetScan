package ru.treenota.netscan;

import org.junit.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

public class IptvSearchViewTest {
    @Test public void actionButtonSwitchesBetweenStartAndStop(){
        assertEquals("Начать поиск",IptvSearchView.actionLabel(false));
        assertEquals("Остановить поиск",IptvSearchView.actionLabel(true));
        assertEquals("Начать поиск",IptvSearchView.actionLabel(false));
    }

    @Test public void confirmedStreamIsNotRepeatedAsUnconfirmedGroup(){
        IptvAutoHit hit=new IptvAutoHit("239.10.37.1",5500,"10.0.0.8","MPEG-TS",true,false,
            "проверка известного адреса · плейлист","",new byte[]{0x47},1);
        List<IptvAutoHit> streams=new ArrayList<>();
        streams.add(hit);
        List<IptvAutoHint> groups=new ArrayList<>();
        groups.add(new IptvAutoHint("239.10.37.1",5500,"UDP multicast",false));
        groups.add(new IptvAutoHint("239.10.37.1",0,"IGMP",false));
        groups.add(new IptvAutoHint("239.10.37.9",5500,"UDP multicast",false));
        List<IptvAutoHint> visible=IptvSearchView.unconfirmedGroups(streams,groups);
        assertEquals(1,IptvSearchView.confirmedStreams(streams).size());
        assertEquals(0,visible.size());
        assertEquals(1,IptvSearchView.cards(streams).size());
        assertEquals(3,groups.size());
        assertTrue(IptvSearchView.sameStream(hit,groups.get(0)));
        assertTrue(IptvSearchView.sameStream(hit,groups.get(1)));
        assertFalse(IptvSearchView.sameStream(hit,groups.get(2)));
    }

    @Test public void extraSectionsStayHiddenWhenEmpty(){
        assertFalse(IptvSearchView.showGroups(new ArrayList<>()));
        assertFalse(IptvSearchView.showServices(new ArrayList<>()));
        List<IptvAutoHint> groups=new ArrayList<>();
        groups.add(new IptvAutoHint("239.10.37.8",0,"IGMP",false));
        assertTrue(IptvSearchView.showGroups(groups));
        List<IptvAutoService> services=new ArrayList<>();
        services.add(new IptvAutoService("Плейлист","",0,"http://tv.local/list.m3u","SAP/SDP",true));
        assertTrue(IptvSearchView.showServices(services));
        assertEquals("Показать неподтверждённые multicast-группы (1)",IptvSearchView.groupsCaption(false,1));
        assertEquals("Скрыть неподтверждённые multicast-группы (1)",IptvSearchView.groupsCaption(true,1));
    }

    @Test public void channelTitleDoesNotRepeatAddressAndEmptyResultWaitsForFinish(){
        IptvAutoHit unnamed=new IptvAutoHit("239.10.37.1",5500,"","MPEG-TS",true,false,"проверка известного адреса","",new byte[0],1);
        IptvAutoHit named=new IptvAutoHit("239.10.37.2",5500,"","MPEG-TS",true,false,"SAP/SDP","Первый",new byte[0],1);
        assertEquals("239.10.37.1:5500",IptvSearchView.streamTitle(unnamed));
        assertEquals("Первый",IptvSearchView.streamTitle(named));
        assertEquals("239.10.37.2:5500",IptvSearchView.streamAddress(named));
        assertFalse(IptvSearchView.showEmptyResult(false,0));
        assertTrue(IptvSearchView.showEmptyResult(true,0));
        assertFalse(IptvSearchView.showEmptyResult(true,21));
        IptvAutoJob job=new IptvAutoJob(1_000);
        job.addStream(unnamed);
        job.addGroup(new IptvAutoHint("239.10.37.1",5500,"UDP multicast",false));
        assertFalse(job.report(2_000).contains(IptvDiscover.empty()));
        assertTrue(job.report(2_000).contains("Неподтверждённые multicast-группы 0"));
        job.finish(3_000,"Поиск завершён");
        assertFalse(job.report(9_000).contains(IptvDiscover.empty()));
        IptvAutoJob empty=new IptvAutoJob(1_000);
        assertFalse(empty.report(2_000).contains(IptvDiscover.empty()));
        empty.finish(3_000,IptvDiscover.empty());
        assertTrue(empty.report(9_000).contains(IptvDiscover.empty()));
    }

    @Test public void selectedSearchModeStaysInSyncWithHighlight(){
        assertTrue(IptvSearchView.autoSelected(false));
        assertFalse(IptvSearchView.manualSelected(false));
        assertEquals("✓  Автоматический поиск",IptvSearchView.modeCaption("Автоматический поиск",true));
        assertEquals("Ручной поиск",IptvSearchView.modeCaption("Ручной поиск",false));
        assertFalse(IptvSearchView.autoSelected(true));
        assertTrue(IptvSearchView.manualSelected(true));
        assertEquals("Автоматический поиск",IptvSearchView.modeCaption("Автоматический поиск",false));
        assertEquals("✓  Ручной поиск",IptvSearchView.modeCaption("Ручной поиск",true));
        assertTrue(IptvSearchView.autoSelected(false));
        assertFalse(IptvSearchView.manualSelected(false));
    }

    @Test public void iptvSettingsOpenSearchOrExistingNetworkChoice(){
        String[] items=IptvSearchView.settingsItems();
        assertEquals(3,items.length);
        assertEquals("Поиск каналов",items[0]);
        assertEquals("IP-конфигурация IPTV",items[1]);
        assertEquals("Версия IGMP",items[2]);
    }
}
