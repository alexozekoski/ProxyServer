package proxyserver.panel;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import github.alexozekoski.http.proxyio.ProxyServer;
import github.alexozekoski.http.server.Server;
import java.io.File;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.LockInfo;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryUsage;
import java.lang.management.RuntimeMXBean;
import java.lang.management.ThreadInfo;
import java.lang.management.ThreadMXBean;
import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.net.ssl.SSLServerSocket;

/**
 * What the Server screen of the panel shows: the servers of the proxy (the
 * HTTP port, and the HTTPS port when an app has {@code ssl}) with their
 * connections, limits and timeouts; the machine and the JVM (CPU, memory,
 * disk, garbage collection); and the threads of the JVM with their stacks.
 *
 * @author alexo
 */
final class PanelServer {

    /**
     * Frames of a stack shown for one thread.
     */
    static final int STACK_FRAMES = 60;

    private PanelServer() {
    }

    // ============================================================ servers

    /**
     * Returns the servers, the machine and the summary of the threads.
     *
     * @param proxy the proxy
     * @return {@code {"servers": [...], "system": {...}, "threads": {...}}}
     */
    static JsonObject overview(ProxyServer proxy) {
        JsonObject json = new JsonObject();
        JsonArray servers = new JsonArray();
        servers.add(server(proxy.getServer(), "http"));
        if (proxy.getHttpsServer() != null) {
            servers.add(server(proxy.getHttpsServer(), "https"));
        }
        json.add("servers", servers);
        json.add("system", system());
        json.add("threads", threadSummary());
        return json;
    }

    private static JsonObject server(Server server, String kind) {
        JsonObject json = server.toJson(false);
        // the clients have their own screen (Connections): only their counts here
        json.remove("http_clients");
        json.remove("websocket_clients");
        json.addProperty("kind", kind);
        json.addProperty("running", server.isRunning());
        json.addProperty("http_clients", server.getHttpClients().size());
        json.addProperty("websocket_clients", server.getWsClients().size());
        json.addProperty("trusted_connections", server.getTrustedConnections());
        json.addProperty("tracked_ips", server.getTrackedIps());
        json.addProperty("max_http_clients", server.getMaxHttpClient());
        json.addProperty("max_websocket_clients", server.getMaxWebSocketClient());
        json.addProperty("http2_max_concurrent_streams", server.getHttp2MaxConcurrentStreams());
        json.addProperty("header_timeout", server.getHeaderTimeout());
        json.addProperty("body_timeout", server.getBodyTimeout());
        json.addProperty("max_header_length", server.getMaxHeaderLength());
        json.addProperty("max_body_length", server.getMaxBodyLength());
        JsonArray trusted = new JsonArray();
        server.getTrustedProxies().forEach(trusted::add);
        json.add("trusted_proxies", trusted);
        ServerSocket socket = server.getServer();
        json.addProperty("tls", socket instanceof SSLServerSocket);
        if (socket instanceof SSLServerSocket ssl) {
            JsonArray protocols = new JsonArray();
            Arrays.stream(ssl.getEnabledProtocols()).forEach(protocols::add);
            json.add("tls_protocols", protocols);
            json.addProperty("tls_cipher_suites", ssl.getEnabledCipherSuites().length);
        }
        if (socket != null && socket.getInetAddress() != null) {
            json.addProperty("address", socket.getInetAddress().getHostAddress());
        }
        if (socket instanceof SSLServerSocket) {
            // HTTP/3: on in the settings, running (it waits for the first certificate), its UDP port and connections
            json.addProperty("http3", server.isHttp3());
            json.addProperty("http3_running", server.isHttp3Running());
            json.addProperty("http3_port", server.isHttp3Running() ? server.getHttp3LocalPort() : 0);
            json.addProperty("http3_connections", server.isHttp3Running() ? server.getHttp3Connections().size() : 0);
            json.addProperty("http3_alt_svc", server.getHttp3AltSvc());
        }
        return json;
    }

    // ============================================================= system

    private static JsonObject system() {
        JsonObject json = new JsonObject();
        RuntimeMXBean runtime = ManagementFactory.getRuntimeMXBean();
        java.lang.management.OperatingSystemMXBean os = ManagementFactory.getOperatingSystemMXBean();
        json.addProperty("os", os.getName() + " " + os.getVersion());
        json.addProperty("arch", os.getArch());
        json.addProperty("cores", os.getAvailableProcessors());
        json.addProperty("load_average", os.getSystemLoadAverage());
        json.addProperty("java", System.getProperty("java.vm.name") + " " + Runtime.version());
        json.addProperty("java_vendor", System.getProperty("java.vendor"));
        json.addProperty("pid", ProcessHandle.current().pid());
        json.addProperty("started_at", runtime.getStartTime());
        json.addProperty("uptime_ms", runtime.getUptime());
        try {
            json.addProperty("host", java.net.InetAddress.getLocalHost().getHostName());
        } catch (Exception ex) {
            // no name for this machine
        }
        if (os instanceof com.sun.management.OperatingSystemMXBean bean) {
            json.addProperty("cpu_system", bean.getCpuLoad());
            json.addProperty("cpu_process", bean.getProcessCpuLoad());
            json.addProperty("cpu_time_ms", bean.getProcessCpuTime() / 1_000_000);
            JsonObject memory = new JsonObject();
            memory.addProperty("total", bean.getTotalMemorySize());
            memory.addProperty("free", bean.getFreeMemorySize());
            memory.addProperty("swap_total", bean.getTotalSwapSpaceSize());
            memory.addProperty("swap_free", bean.getFreeSwapSpaceSize());
            json.add("memory", memory);
        }
        MemoryUsage heap = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();
        MemoryUsage nonHeap = ManagementFactory.getMemoryMXBean().getNonHeapMemoryUsage();
        JsonObject java = new JsonObject();
        java.addProperty("heap_used", heap.getUsed());
        java.addProperty("heap_committed", heap.getCommitted());
        java.addProperty("heap_max", heap.getMax());
        java.addProperty("non_heap_used", nonHeap.getUsed());
        json.add("java_memory", java);
        JsonArray gcs = new JsonArray();
        for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
            JsonObject item = new JsonObject();
            item.addProperty("name", gc.getName());
            item.addProperty("count", gc.getCollectionCount());
            item.addProperty("time_ms", gc.getCollectionTime());
            gcs.add(item);
        }
        json.add("gc", gcs);
        JsonArray disks = new JsonArray();
        for (File root : File.listRoots()) {
            if (root.getTotalSpace() <= 0) {
                continue;
            }
            JsonObject item = new JsonObject();
            item.addProperty("path", root.getPath());
            item.addProperty("total", root.getTotalSpace());
            item.addProperty("free", root.getUsableSpace());
            disks.add(item);
        }
        json.add("disks", disks);
        return json;
    }

    // ============================================================ threads

    private static JsonObject threadSummary() {
        ThreadMXBean threads = ManagementFactory.getThreadMXBean();
        JsonObject json = new JsonObject();
        json.addProperty("live", threads.getThreadCount());
        json.addProperty("peak", threads.getPeakThreadCount());
        json.addProperty("daemon", threads.getDaemonThreadCount());
        json.addProperty("started", threads.getTotalStartedThreadCount());
        return json;
    }

    /**
     * The platform threads alive now, by id: the {@link ThreadMXBean} gives
     * ids and names only, the thread group comes from the thread itself.
     */
    private static Map<Long, Thread> liveThreads() {
        ThreadGroup root = Thread.currentThread().getThreadGroup();
        while (root.getParent() != null) {
            root = root.getParent();
        }
        Thread[] all = new Thread[root.activeCount() * 2 + 16];
        int count = root.enumerate(all, true);
        Map<Long, Thread> map = new HashMap<>();
        for (int i = 0; i < count; i++) {
            map.put(all[i].threadId(), all[i]);
        }
        return map;
    }

    /**
     * Whether the JVM created the thread by itself ("native"), not this
     * program: the threads of the {@code system} group (Reference Handler,
     * Finalizer, Signal Dispatcher, Attach Listener...), the innocuous threads
     * of the JDK (Common-Cleaner, the I/O pollers such as MasterPoller) and
     * the carriers of the virtual threads. A platform thread that a virtual
     * thread of this program creates is in the {@code VirtualThreads} group,
     * so it counts as this program's.
     */
    static boolean isJvmThread(Thread thread) {
        if (thread == null) {
            return false;
        }
        if (thread.getClass().getName().startsWith("jdk.internal.") || "DestroyJavaVM".equals(thread.getName())) {
            return true; // InnocuousThread, CarrierThread; the launcher's thread after main
        }
        ThreadGroup group = thread.getThreadGroup();
        if (group == null) {
            return false; // ended meanwhile
        }
        String name = group.getName();
        return group.getParent() == null || "InnocuousThreadGroup".equals(name) || "CarrierThreads".equals(name);
    }

    /**
     * Adds {@code "origin"} ({@code "jvm"}: a native thread of the JVM,
     * {@code "app"}: created by this program) and {@code "group"}.
     */
    private static void addOrigin(JsonObject json, Thread thread) {
        json.addProperty("origin", thread == null ? null : isJvmThread(thread) ? "jvm" : "app");
        ThreadGroup group = thread == null ? null : thread.getThreadGroup();
        json.addProperty("group", group == null ? null : group.getName());
    }

    /**
     * Returns a page of the threads of the JVM.
     *
     * @param page page, from 1
     * @param size threads per page
     * @param q text in the name, or {@code null}
     * @param state a {@link Thread.State} name, or {@code null} for all
     * @param sort {@code cpu} (default) or {@code name}
     * @return {@code {"page", "size", "total", "states": {...}, "origins": {"jvm", "app"}, "summary": {...}, "items": [...]}}
     */
    static JsonObject threads(int page, int size, String q, String state, String sort) {
        ThreadMXBean bean = ManagementFactory.getThreadMXBean();
        boolean cpu = bean.isThreadCpuTimeSupported() && bean.isThreadCpuTimeEnabled();
        ThreadInfo[] infos = bean.getThreadInfo(bean.getAllThreadIds(), 0);
        Map<Long, Thread> alive = liveThreads();
        int jvmCount = 0;
        int appCount = 0;
        String needle = q == null || q.isBlank() ? null : q.trim().toLowerCase(Locale.ROOT);
        String wanted = state == null || state.isBlank() ? null : state.trim().toUpperCase(Locale.ROOT);
        Map<String, Integer> states = new LinkedHashMap<>();
        for (Thread.State each : Thread.State.values()) {
            states.put(each.name(), 0);
        }
        List<JsonObject> items = new ArrayList<>();
        for (ThreadInfo info : infos) {
            if (info == null) {
                continue; // ended meanwhile
            }
            states.merge(info.getThreadState().name(), 1, Integer::sum);
            Thread thread = alive.get(info.getThreadId());
            if (isJvmThread(thread)) {
                jvmCount++;
            } else if (thread != null) {
                appCount++;
            }
            if (wanted != null && !info.getThreadState().name().equals(wanted)) {
                continue;
            }
            if (needle != null && !info.getThreadName().toLowerCase(Locale.ROOT).contains(needle)) {
                continue;
            }
            JsonObject item = new JsonObject();
            item.addProperty("id", info.getThreadId());
            item.addProperty("name", info.getThreadName());
            item.addProperty("state", info.getThreadState().name());
            item.addProperty("daemon", info.isDaemon());
            item.addProperty("priority", info.getPriority());
            addOrigin(item, thread);
            long time = cpu ? bean.getThreadCpuTime(info.getThreadId()) : -1;
            item.addProperty("cpu_ms", time < 0 ? -1 : time / 1_000_000);
            item.addProperty("blocked_count", info.getBlockedCount());
            item.addProperty("waited_count", info.getWaitedCount());
            item.addProperty("lock", info.getLockName());
            items.add(item);
        }
        Comparator<JsonObject> order = "name".equals(sort)
                ? Comparator.comparing(item -> item.get("name").getAsString().toLowerCase(Locale.ROOT))
                : Comparator.comparingLong((JsonObject item) -> item.get("cpu_ms").getAsLong()).reversed();
        items.sort(order);
        int safeSize = Math.max(1, Math.min(500, size));
        int safePage = Math.max(1, page);
        JsonArray list = new JsonArray();
        items.stream().skip((long) (safePage - 1) * safeSize).limit(safeSize).forEach(list::add);
        JsonObject json = new JsonObject();
        json.addProperty("page", safePage);
        json.addProperty("size", safeSize);
        json.addProperty("total", items.size());
        json.addProperty("cpu_time", cpu);
        JsonObject stateCounts = new JsonObject();
        states.forEach(stateCounts::addProperty);
        json.add("states", stateCounts);
        JsonObject origins = new JsonObject();
        origins.addProperty("jvm", jvmCount);
        origins.addProperty("app", appCount);
        json.add("origins", origins);
        json.add("summary", threadSummary());
        json.add("items", list);
        return json;
    }

    /**
     * Returns one thread with its stack, or {@code null} when it ended.
     *
     * @param id the thread id
     * @return the thread
     */
    static JsonObject thread(long id) {
        ThreadMXBean bean = ManagementFactory.getThreadMXBean();
        ThreadInfo info = bean.getThreadInfo(id, STACK_FRAMES);
        if (info == null) {
            return null;
        }
        JsonObject json = new JsonObject();
        json.addProperty("id", info.getThreadId());
        json.addProperty("name", info.getThreadName());
        json.addProperty("state", info.getThreadState().name());
        json.addProperty("daemon", info.isDaemon());
        json.addProperty("priority", info.getPriority());
        addOrigin(json, liveThreads().get(id));
        long time = bean.isThreadCpuTimeSupported() && bean.isThreadCpuTimeEnabled() ? bean.getThreadCpuTime(id) : -1;
        json.addProperty("cpu_ms", time < 0 ? -1 : time / 1_000_000);
        long user = bean.isThreadCpuTimeSupported() && bean.isThreadCpuTimeEnabled() ? bean.getThreadUserTime(id) : -1;
        json.addProperty("user_ms", user < 0 ? -1 : user / 1_000_000);
        json.addProperty("blocked_count", info.getBlockedCount());
        json.addProperty("blocked_ms", info.getBlockedTime());
        json.addProperty("waited_count", info.getWaitedCount());
        json.addProperty("waited_ms", info.getWaitedTime());
        json.addProperty("in_native", info.isInNative());
        json.addProperty("suspended", info.isSuspended());
        LockInfo lock = info.getLockInfo();
        json.addProperty("lock", lock == null ? null : lock.toString());
        json.addProperty("lock_owner", info.getLockOwnerName());
        json.addProperty("lock_owner_id", info.getLockOwnerId() < 0 ? null : info.getLockOwnerId());
        JsonArray frames = new JsonArray();
        for (StackTraceElement element : info.getStackTrace()) {
            JsonObject frame = new JsonObject();
            frame.addProperty("class", element.getClassName());
            frame.addProperty("method", element.getMethodName());
            frame.addProperty("file", element.getFileName());
            frame.addProperty("line", element.getLineNumber());
            frame.addProperty("native", element.isNativeMethod());
            frames.add(frame);
        }
        json.add("stack", frames);
        json.addProperty("stack_cut", frames.size() >= STACK_FRAMES);
        return json;
    }
}
