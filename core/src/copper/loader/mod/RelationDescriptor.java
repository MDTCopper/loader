package copper.loader.mod;

import copper.loader.version.*;

/**
 * A dependency or conflict descriptor: a mod id paired with a version filter.
 */
public class RelationDescriptor {
    /** Target mod id. */
    public String id;
    /** Version filter that must be satisfied. */
    public IVersionFilter version;
}
