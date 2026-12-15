package com.wickidcow.doctorfixture;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Arrays;
import org.bukkit.inventory.ItemStack;

/** Runs the real production sync classifier on independent detached copies only. */
final class ModelAudit {
    private static final String ROOT = "io.github.thebusybiscuit.slimefun4.core.services.stability.";
    private final Class<?> service = Class.forName(ROOT + "ResourcePackDoctorService");
    private final Class<?> plan = Class.forName(ROOT + "NumericPackRefreshPlan");
    private final Class<?> executor = Class.forName(ROOT + "ItemModelEnableExecutor");
    private final Class<?> report = Class.forName(ROOT + "ItemDoctorReport");
    private final Constructor<?> counter = report.getDeclaredConstructor(boolean.class);
    private final Method inspect = method(executor, "inspectItem", ItemStack.class, report);
    private final Method conflicts = method(report, "getItemModelConflicts");
    private final Method failures = method(report, "getFailures");
    private final Method deferred = method(report, "getItemModelReadinessDeferrals");
    private final Method validate = method(service, "sameExceptFirstModel", ItemStack.class, ItemStack.class);
    private final Object runner;

    ModelAudit() throws Exception {
        Object policy = method(service, "numericPlan", String.class).invoke(null, "sync");
        Constructor<?> ctor = executor.getDeclaredConstructor(boolean.class, plan);
        ctor.setAccessible(true);
        counter.setAccessible(true);
        runner = ctor.newInstance(true, policy);
    }

    private static Method method(Class<?> type, String name, Class<?>... parameters) throws Exception {
        Method value = type.getDeclaredMethod(name, parameters);
        value.setAccessible(true);
        return value;
    }

    private static long count(Method getter, Object result) throws Exception {
        return ((Number) getter.invoke(result)).longValue();
    }

    String classify(byte[] original, ItemStack fresh) throws Exception {
        var item = ItemStack.deserializeBytes(original);
        byte[] before = item.serializeAsBytes();
        var result = counter.newInstance(true);
        boolean changed = (boolean) inspect.invoke(runner, item, result);
        if (count(failures, result) != 0) return "EXECUTOR_FAILURE";
        if (!changed) {
            if (!Arrays.equals(before, item.serializeAsBytes())) return "MUTATED_WITHOUT_CHANGE";
            if (count(conflicts, result) != 0) return "CONFLICT";
            if (count(deferred, result) != 0) return "DEFERRED";
            return "UNCHANGED";
        }
        var source = ItemStack.deserializeBytes(original);
        if (!(boolean) validate.invoke(null, source, item) || item.equals(source)) return "UNEXPECTED_CHANGE";
        byte[] once = item.serializeAsBytes();
        Object again = counter.newInstance(true);
        if ((boolean) inspect.invoke(runner, item, again) || count(failures, again) != 0
                || !Arrays.equals(once, item.serializeAsBytes())) return "REPLAY_FAILURE";
        return item.isSimilar(fresh) ? "MODEL_AND_MATCH" : "MODEL_ONLY";
    }
}
