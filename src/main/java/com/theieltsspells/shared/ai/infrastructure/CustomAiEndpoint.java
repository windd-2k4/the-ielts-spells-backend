package com.theieltsspells.shared.ai.infrastructure;

import com.theieltsspells.shared.application.BusinessRuleException;
import java.net.InetAddress;
import java.net.URI;

/** Server-side trust boundary for Admin-provided outbound destinations. */
public final class CustomAiEndpoint {
    private CustomAiEndpoint() { }
    public static String validate(String value, boolean allowPrivate) {
        try {
            URI uri = URI.create(value.trim());
            if (uri.getHost() == null || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                    || (!"https".equals(uri.getScheme()) && !(allowPrivate && "http".equals(uri.getScheme())))) throw new IllegalArgumentException();
            if (!allowPrivate) {
                for (var address : InetAddress.getAllByName(uri.getHost())) {
                    byte[] bytes = address.getAddress();
                    int first = bytes[0] & 255, second = bytes[1] & 255;
                    if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                            || address.isSiteLocalAddress() || address.isMulticastAddress()
                            || bytes.length == 16 && (first & 254) == 252
                            || bytes.length == 4 && (first == 0 || first >= 224 || first == 100 && second >= 64 && second <= 127)) throw new IllegalArgumentException();
                }
            }
            return uri.toASCIIString().replaceFirst("/+$", "");
        } catch (Exception exception) {
            throw new BusinessRuleException("Base URL phải là địa chỉ HTTPS công khai hợp lệ, không chứa tài khoản, query hoặc fragment.");
        }
    }
}
