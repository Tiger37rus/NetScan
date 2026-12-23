package ru.treenota.netscan;

final class ProbeCases {
    private static int total;
    private static void expect(boolean ok) {
        if (!ok) throw new AssertionError("case " + (total+1));
        total++;
    }
    static void run() {
        total=0;
        expect(Probe.family(0xb95,0x1790).contains("ASIX"));
        expect(Probe.family(0xbda,0x8153).contains("Realtek"));
        expect(Probe.family(0xb95,0x8153)==null);
        expect(Probe.hex(3,2).equals("03"));
        byte[] raw = {18,1,0,2,0,0,0,64,(byte)0x95,11,(byte)0x90,23,0,2,0,0,0,3};
        expect("0200".equals(Probe.revision(raw,0xb95,0x1790)));
        expect(Probe.revision(raw,0xb95,1)==null);
        expect(Probe.revision(null,0,0)==null);
        for (int i=0;i<18;i++) expect(Probe.revision(new byte[i],0,0)==null);
        raw[8]=(byte)0xda; raw[10]=0x53; raw[11]=(byte)0x81; raw[13]=0x31; raw[17]=2;
        expect("3100".equals(Probe.revision(raw,0xbda,0x8153)));
        raw[1]=2;
        expect(Probe.revision(raw,0xbda,0x8153)==null);
        for (boolean grant : new boolean[]{true,false}) {
            for (boolean release : new boolean[]{true,false}) {
                int[] calls={0,0};
                StringBuilder log=new StringBuilder();
                Probe.check(new Probe.Port() {
                    public boolean claim() { calls[0]++; return grant; }
                    public boolean release() { calls[1]++; return release; }
                },log);
                expect(calls[0]==1 && calls[1]==(grant ? 1 : 0));
                expect(log.toString().contains(grant ? (release ? "release OK" : "release FAIL") : "отказ"));
            }
        }
        System.out.println("PASS: " + total + " assertions");
    }
    public static void main(String[] args) { run(); }
}
