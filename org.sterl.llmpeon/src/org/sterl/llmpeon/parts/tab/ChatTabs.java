package org.sterl.llmpeon.parts.tab;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import org.osgi.framework.FrameworkUtil;
import org.sterl.llmpeon.parts.ai.PeonAiService;

/**
 * The per-workbench chat-tabs registry (issue #190, Jon's point 4 / ground rule GR-4): knows
 * every open tab's service and which one is active. It REPLACES the static
 * {@code PeonAiService.current} handle — an instance owned by the chat view host
 * ({@code AIChatView}), published as an OSGi service so the JFace preference pages can reach it
 * without an injection point (they are framework-instantiated; verified: no public E4-context
 * path exists, {@code Bundle.getBundleContext()} does).
 *
 * <p>Shaped to be replaced by the core {@code LaneRegistry} when it lands (same contract:
 * "knows all lanes and the active one; replaces every static current").</p>
 *
 * <p><b>Threading:</b> register/unregister/setActive happen on the UI thread (view lifecycle,
 * tab selection); {@link #activeService()} is read by the preference UI (UI thread too) — a
 * plain {@link ArrayList} is therefore sufficient by design. Do not call from job threads.</p>
 */
public class ChatTabs {

    private final List<PeonAiService> services = new ArrayList<>();
    private PeonAiService active;

    /** A duplicate or null registration is ignored. */
    public void register(PeonAiService service) {
        if (service != null && !services.contains(service)) {
            services.add(service);
        }
    }

    /** Removing a service also clears the active flag — the next read falls back to the last remaining tab. */
    public void unregister(PeonAiService service) {
        if (service == null) return;
        if (services.remove(service) && service == active) {
            active = null;
        }
    }

    /** Only a registered service can become active; unknown/null is ignored. */
    public void setActive(PeonAiService service) {
        if (service != null && services.contains(service)) {
            active = service;
        }
    }

    /**
     * The active tab's service. Before the first activation — or after the active tab closed —
     * the most recently opened tab stands in, so the preference pages always target a visible
     * tab while any tab exists.
     */
    public Optional<PeonAiService> activeService() {
        if (active != null && services.contains(active)) {
            return Optional.of(active);
        }
        return services.isEmpty() ? Optional.empty() : Optional.of(services.get(services.size() - 1));
    }

    /** For the config widgets: {@code null} while no chat view is open — they keep their "disabled" behaviour. */
    public Supplier<PeonAiService> serviceSupplier() {
        return () -> activeService().orElse(null);
    }

    public int size() {
        return services.size();
    }

    /** View teardown: forget everything (the OSGi registration is unregistered by the host). */
    public void dispose() {
        services.clear();
        active = null;
    }

    // -------------------------------------------------------------------------
    // OSGi lookup — the reach for the JFace preference pages (verified GR-4 shape:
    // stateless, fully parameterized; tests bypass it by injecting a registry/supplier)
    // -------------------------------------------------------------------------

    /**
     * The registry published by the chat view, or {@code null} while no chat view is open.
     * The preference pages are framework-instantiated and have NO injection point (and no
     * public E4-context path exists from a page — verified on Eclipse 2026-12), so the OSGi
     * service registry is the instance-based reach: the view registers itself in
     * {@code createPartControl} and unregisters in {@code @PreDestroy}.
     *
     * <p>Known edge: two workbench windows each publish one registry; {@code getService}
     * resolves one of them — the main IDE has a single window in practice.</p>
     */
    public static ChatTabs lookup(Class<?> caller) {
        var bundle = FrameworkUtil.getBundle(caller);
        if (bundle == null) return null;
        var context = bundle.getBundleContext();
        //System.out.println("ChatTabs.lookup: bundle=" + bundle + " context=" + context);
        if (context == null) return null;
        var ref = context.getServiceReference(ChatTabs.class);
        //System.out.println("ChatTabs.lookup: ref=" + ref);
        if (ref == null) return null;
        var service = context.getService(ref);
        //System.out.println("ChatTabs.lookup: service=" + service);
        context.ungetService(ref); // the owning view keeps the registry alive until it unregisters — short reads are safe
        return service instanceof ChatTabs tabs ? tabs : null;
       
    }

    /** Convenience for the config pages: the active tab's service, or {@code null} while no chat view is open. */
    public static PeonAiService activeServiceOrNull(Class<?> caller) {
        var tabs = lookup(caller);
        return tabs == null ? null : tabs.activeService().orElse(null);
    }
}