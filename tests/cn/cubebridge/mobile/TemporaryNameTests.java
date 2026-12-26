// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

public final class TemporaryNameTests {
    private static final String OLD="测试手机 01", NAME="WCU_MY22_AB09";
    private static final class Phone implements TemporaryName.Host {
        String name=OLD, old, lease, requested;
        boolean reject, later, offline, denied, failSave, failClear, editedDuringSave;
        int writes;
        public String current() {
            if (denied) throw new SecurityException();
            return offline ? null : name;
        }
        public boolean rename(String value) {
            assert old!=null && lease!=null && !offline && !denied;
            assert (name.equals(old) && value.equals(lease)) ||
                   (name.equals(lease) && value.equals(old));
            writes++;
            if (reject) return false;
            requested=value;
            if (!later) complete();
            return true;
        }
        void complete() { name=requested; requested=null; }
        public String original() { return old; }
        public String leased() { return lease; }
        public boolean save(String original,String leased) {
            assert original.equals(name) && leased!=null;
            if (failSave) return false;
            old=original; lease=leased;
            if (editedDuringSave) name="新名称";
            return true;
        }
        public boolean clear() {
            if (failClear) return false;
            old=lease=null;
            return true;
        }
    }
    public static void main(String[] args) {
        Phone p=new Phone();
        TemporaryName t=new TemporaryName(p);
        assert !t.pending() && !t.applied() && t.restore();
        for (String bad:new String[]{null,"","GANi4_A","GANi4_A71X","WCU_MY33_AB09","QY-QYSC-S-123","GAN251Ui_FFFFx","WCU_MY22_123",
                "WCU_MY22_G123","WCU_MY22_12345","WCU_MY22_1234\n"," WCU_MY22_1234"})
            assert !t.begin(bad);
        for(String n:new String[]{"QY-QYSC-S-123F","WCU_MY32_AB09","GAN251Ui_AB09","GAN356iCarry","GANi30rb","GANi4_12AF"}){
            Phone phone=new Phone();
            TemporaryName lease=new TemporaryName(phone);
            assert lease.begin(n) && lease.applied() && n.equals(phone.name);
            assert !lease.begin(NAME) && new TemporaryName(phone).restore() && OLD.equals(phone.name);
        }
        p.name=NAME;
        assert !t.begin(NAME) && !t.pending();
        p.name="";
        assert !t.begin(NAME);
        p.name=OLD;
        p.offline=true;
        assert !t.begin(NAME);
        p.offline=false; p.failSave=true;
        assert !t.begin(NAME) && p.writes==0;
        p.failSave=false; p.editedDuringSave=true;
        assert !t.begin(NAME) && !t.pending() && p.writes==0 && p.name.equals("新名称");
        p.name=OLD; p.editedDuringSave=false; p.reject=true;
        assert !t.begin(NAME) && !t.pending() && p.name.equals(OLD);
        p.reject=false;
        assert t.begin(NAME) && t.applied() && t.pending();
        assert !t.begin("WCU_MY22_BEEF") && OLD.equals(p.old);
        int writes=p.writes;
        p.offline=true;
        assert !t.restore() && !t.applied() && t.pending();
        p.offline=false; p.denied=true;
        assert !t.restore() && t.pending() && p.writes==writes;
        p.denied=false; p.reject=true;
        assert !t.restore() && t.pending() && t.applied();
        p.reject=false;
        // Restart after the OS accepted the temporary name.
        t=new TemporaryName(p);
        assert t.restore() && !t.pending() && p.name.equals(OLD);
        writes=p.writes;
        assert t.restore() && p.writes==writes;

        p.later=true;
        assert t.begin(NAME) && t.pending() && !t.applied();
        p.complete();
        assert t.applied() && !t.restore() && t.pending();
        p.complete();
        writes=p.writes;
        p.failClear=true;
        assert !t.restore() && t.pending() && p.writes==writes;
        p.failClear=false;
        assert t.restore() && p.writes==writes && !t.pending();
        p.later=false;
        assert t.begin(NAME);
        writes=p.writes;
        p.name="用户新名称";
        assert t.restore() && !t.pending() && p.writes==writes && p.name.equals("用户新名称");
        p.lease=NAME;
        assert !t.restore() && t.pending() && !t.begin(NAME) && p.writes==writes;
        System.out.println("TemporaryNameTests PASS: validation, opt-in, persistence, OS refusal, delayed changes, restart, manual edits");
    }
}
