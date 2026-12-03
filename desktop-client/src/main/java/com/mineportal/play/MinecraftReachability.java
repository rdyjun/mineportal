package com.mineportal.play;

import com.mineportal.protocol.MinecraftAddressResolver;
import com.mineportal.protocol.MinecraftStatusProbe;
import org.geysermc.mcprotocollib.protocol.codec.MinecraftCodec;

/** Local server-list ping. Failure means offline; the result is not a MinePortal connection. */
public final class MinecraftReachability implements PlayModel.Reachability {

  @Override
  public boolean online(String host, int port) {
    try {
      MinecraftAddressResolver.ResolvedEndpoint endpoint =
          new MinecraftAddressResolver().resolve(host, port, false);
      MinecraftStatusProbe.probe(endpoint, MinecraftCodec.CODEC.getProtocolVersion());
      return true;
    } catch (Exception ignored) {
      return false;
    }
  }
}
