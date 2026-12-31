package dev.openbrain.context.application.port;

import dev.openbrain.context.application.CircleView;
import dev.openbrain.identity.UserId;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

public interface CircleRepository {
    long insert(UserId owner, String name, @Nullable String description, String visibility,
            List<CircleView.ItemView> items);

    /** Replaces name, description, visibility and all items; returns false if the owner does not match. */
    boolean replace(long id, UserId owner, String name, @Nullable String description, String visibility,
            List<CircleView.ItemView> items);

    boolean delete(long id, UserId owner);

    /** The circle if the viewer owns it or it is shared. */
    Optional<CircleView> find(long id, UserId viewer);

    /** Circles the viewer owns. */
    List<CircleView> listOwn(UserId owner);
}
