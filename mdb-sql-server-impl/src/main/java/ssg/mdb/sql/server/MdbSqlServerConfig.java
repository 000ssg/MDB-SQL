package ssg.mdb.sql.server;

import ssg.mdb.api.FragmentStore;
import ssg.mdb.api.TableDescriptorStore;
import ssg.mdb.distributed.api.ClusterConfig;
import ssg.mdb.tx.TransactionManager;
import ssg.pex.sql.dialects.DialectDatabase;

import java.nio.file.Path;

/**
 * Immutable configuration record for {@link MdbSqlServer}.
 *
 * <p>Use the {@link Builder} to construct instances. The {@code clusterConfig}
 * field is optional (default {@code null}): when set, the server starts a
 * distributed MDB node (MASTER or REMOTE) before accepting SQL connections.
 */
public record MdbSqlServerConfig(
        String host,
        int port,
        DialectDatabase.DialectType defaultDialect,
        boolean olapEnabled,
        boolean streamingEnabled,
        String defaultNamespace,
        FragmentStore fragmentStore,
        TableDescriptorStore descriptorStore,
        TransactionManager txManager,
        Path basePath,
        ClusterConfig clusterConfig   // null = standalone
) {
    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private String host = "localhost";
        private int port = 5432;
        private DialectDatabase.DialectType defaultDialect = DialectDatabase.DialectType.POSTGRESQL;
        private boolean olapEnabled = false;
        private boolean streamingEnabled = false;
        private String defaultNamespace = "public";
        private FragmentStore fragmentStore;
        private TableDescriptorStore descriptorStore;
        private TransactionManager txManager;
        private Path basePath;
        private ClusterConfig clusterConfig = null;

        public Builder host(String h)                       { this.host = h; return this; }
        public Builder port(int p)                          { this.port = p; return this; }
        public Builder defaultDialect(DialectDatabase.DialectType d) { this.defaultDialect = d; return this; }
        public Builder olapEnabled(boolean v)               { this.olapEnabled = v; return this; }
        public Builder streamingEnabled(boolean v)          { this.streamingEnabled = v; return this; }
        public Builder defaultNamespace(String ns)          { this.defaultNamespace = ns; return this; }
        public Builder fragmentStore(FragmentStore s)       { this.fragmentStore = s; return this; }
        public Builder descriptorStore(TableDescriptorStore s) { this.descriptorStore = s; return this; }
        public Builder txManager(TransactionManager t)      { this.txManager = t; return this; }
        public Builder basePath(Path p)                     { this.basePath = p; return this; }
        public Builder clusterConfig(ClusterConfig cc)      { this.clusterConfig = cc; return this; }

        public MdbSqlServerConfig build() {
            return new MdbSqlServerConfig(host, port, defaultDialect, olapEnabled, streamingEnabled,
                    defaultNamespace, fragmentStore, descriptorStore, txManager, basePath,
                    clusterConfig);
        }
    }
}
