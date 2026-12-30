package io.github.mirco104.budget.common;

import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;

/** Requests to other services give up after a while, so a service that hangs never holds a thread of the app. */
public final class OutgoingRequests {

    private OutgoingRequests() {
    }

    /** The timeout counts once for connecting and once for the answer. */
    public static ClientHttpRequestFactory within(Duration timeout) {
        JdkClientHttpRequestFactory requests =
                new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(timeout).build());
        requests.setReadTimeout(timeout);
        return requests;
    }
}
