package com.mineportal.play;

import java.io.IOException;
import java.util.List;

/** Uploads and downloads a server list. The desktop shell and a later mobile shell share this. */
public interface ServerListTransport {

  record Uploaded(String code, String expiresAt) {}

  Uploaded upload(List<ServerListMerge.Entry> servers) throws IOException;

  List<ServerListMerge.Entry> download(String code) throws IOException;
}
