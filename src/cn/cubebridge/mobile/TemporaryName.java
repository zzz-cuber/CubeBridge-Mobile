// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

/** Main-thread lease for a user-approved temporary adapter name. */
final class TemporaryName {
    interface Host {
        String current(); // null if the adapter is off or inaccessible
        boolean rename(String value); // accepted, possibly still pending
        String original();
        String leased();
        boolean save(String original,String leased); // persist both before rename
        boolean clear();
    }

    private final Host host;
    TemporaryName(Host host) { this.host=host; }

    private static boolean present(String value) {
        return value!=null && !value.isEmpty();
    }
    private static boolean supported(String value) {
        return value!=null && (value.equals(OutputCodec.GAN_NAME) || value.equals(GanTwo.I3_NAME) ||
                value.matches("(?:WCU_MY(?:22|32)_|QY-QYSC-S-|XMD-TornadoV4-i-|GANi4_|GAN251Ui_)[0-9A-F]{4}"));
    }

    boolean pending() {
        try { return present(host.leased()) || present(host.original()); }
        catch (RuntimeException unavailable) { return true; } // never overwrite an unreadable backup
    }

    boolean applied() {
        try {
            String lease=host.leased();
            return supported(lease) && present(host.original()) && lease.equals(host.current());
        } catch (RuntimeException unavailable) { return false; }
    }

    boolean begin(String suggested) {
        if (!supported(suggested) || pending()) return false;
        try {
            String old=host.current();
            if (!present(old) || suggested.equals(old) || !host.save(old,suggested)) return false;
            // A settings edit can arrive while the backup is being committed.
            if (!old.equals(host.current())) {
                host.clear(); // no change requested from the adapter
                return false;
            }
            if (host.rename(suggested)) return true;
            if (old.equals(host.current())) host.clear();
        } catch (RuntimeException unavailable) {
            // A permission change can interrupt the operation after a write.
            // Keep any persisted record until the adapter is readable again.
        }
        return false;
    }

    // Call after any outstanding begin request has settled. A true result
    // means the lease is closed. A false result can be retried later.
    boolean restore() {
        try {
            String lease=host.leased(), old=host.original();
            if (!present(lease) && !present(old)) return true;
            if (!supported(lease) || !present(old) || lease.equals(old)) return false;
            String now=host.current();
            if (!present(now)) return false;
            // Already restored or manually changed. Preserve the current name.
            if (!lease.equals(now)) return host.clear();
            if (!host.rename(old)) return false;
            return old.equals(host.current()) && host.clear();
        } catch (RuntimeException unavailable) { return false; }
    }
}
