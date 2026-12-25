package dev.turboism.sdk.cubism.owuserdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.owuserdata.OwUserDataService.UserDataEntrySnapshot;
import dev.turboism.sdk.cubism.owuserdata.OwUserDataService.UserDataSnapshot;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

final class OwUserDataServiceTest {

    @Test
    void unavailableSentinelFailsClosedAndCubismFacadeDefaultsToUnavailable() {
        final CubismFacade facade = (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (proxy, method, args) -> {
                    if (method.isDefault()) {
                        return java.lang.reflect.InvocationHandler.invokeDefault(proxy, method, args);
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        final OwUserDataService service = facade.owUserData();

        final IllegalStateException listEx = assertThrows(IllegalStateException.class, service::listUserData);
        assertTrue(listEx.getMessage().contains("listUserData"));
        assertThrows(IllegalStateException.class, () -> service.importUserData(Path.of("model.userdata3.json")));
        assertThrows(IllegalStateException.class, service::unloadUserData);
    }

    @Test
    void snapshotDefensivelyCopiesEntries() {
        final List<UserDataEntrySnapshot> entries =
                new ArrayList<>(List.of(new UserDataEntrySnapshot("ArtMesh", "D_EYE", "highlight")));
        final UserDataSnapshot snapshot = new UserDataSnapshot(true, "model.userdata3.json", entries);
        entries.clear();
        assertEquals(1, snapshot.entries().size());
        assertEquals("D_EYE", snapshot.entries().get(0).targetId());
    }
}
