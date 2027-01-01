package com.atoms.builder.client;

import com.atoms.common.tree.Framework;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SandboxClientTest {

    @Test
    void reactBuildCommandLinksReactNodeModules() {
        String cmd = SandboxClient.buildCommand(Framework.REACT);
        assertTrue(cmd.contains("/opt/atoms/node_modules-react /workspace/node_modules"), cmd);
        assertTrue(cmd.contains("npm run build"), cmd);
    }

    @Test
    void vueBuildCommandLinksVueNodeModules() {
        String cmd = SandboxClient.buildCommand(Framework.VUE);
        assertTrue(cmd.contains("/opt/atoms/node_modules-vue /workspace/node_modules"), cmd);
        assertTrue(cmd.contains("npm run build"), cmd);
    }

    @Test
    @SuppressWarnings("unchecked")
    void buildContainerUses1gMemoryAnd768mNodeHeap() {
        SandboxClient client = new SandboxClient("http://127.0.0.1:2375", "atoms-builder-image:latest", 120, 500);
        Map<String, Object> body = client.createContainerBody(Path.of("/data/atoms/build-tmp/job1"), Framework.REACT);
        Map<String, Object> hostConfig = (Map<String, Object>) body.get("HostConfig");
        assertEquals(1024L * 1024 * 1024, hostConfig.get("Memory"));
        assertEquals(1024L * 1024 * 1024, hostConfig.get("MemorySwap"));
        List<String> env = (List<String>) body.get("Env");
        assertTrue(env.contains("NODE_OPTIONS=--max-old-space-size=768"), env.toString());
    }
}
