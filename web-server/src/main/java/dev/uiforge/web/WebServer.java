package dev.uiforge.web;

import io.netty.bootstrap.ServerBootstrap;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelOption;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.MultiThreadIoEventLoopGroup;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.channel.nio.NioIoHandler;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.codec.http.DefaultFullHttpResponse;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpObjectAggregator;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpServerCodec;
import io.netty.handler.codec.http.HttpVersion;
import io.netty.handler.codec.http.QueryStringDecoder;
import io.netty.handler.codec.http.websocketx.CloseWebSocketFrame;
import io.netty.handler.codec.http.websocketx.TextWebSocketFrame;
import io.netty.handler.codec.http.websocketx.WebSocketFrame;
import io.netty.handler.codec.http.websocketx.WebSocketServerProtocolConfig;
import io.netty.handler.codec.http.websocketx.WebSocketServerProtocolHandler;
import io.netty.handler.timeout.ReadTimeoutHandler;
import io.netty.util.AttributeKey;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Embedded HTTP + WebSocket server on Paper's bundled Netty (docs/adr/0003-embedded-web-server.md).
 *
 * <p>Own event loops (1 acceptor, 2 workers) so nothing here ever touches Minecraft's network threads. Routes run
 * on the worker threads and must not call Bukkit; the plugin layer hops to the main thread where needed. Every
 * response gets conservative security headers; the request size limit is enforced by the aggregator and read
 * timeouts drop idle connections.</p>
 */
public final class WebServer {

    private static final AttributeKey<WsConnection> WS_CONN = AttributeKey.valueOf("uiforge.ws");

    private final WebServerSettings settings;
    private final int maxRequestBytes;
    private final List<HttpRoute> routes = new CopyOnWriteArrayList<>();
    private final Map<String, WebSocketEndpoint> endpoints = new HashMap<>();
    private final Consumer<String> log;
    private final AtomicBoolean running = new AtomicBoolean();
    private EventLoopGroup boss;
    private EventLoopGroup workers;
    private Channel channel;

    public WebServer(WebServerSettings settings, int maxRequestBytes, Consumer<String> log) {
        this.settings = settings;
        this.maxRequestBytes = maxRequestBytes;
        this.log = log;
    }

    public WebServer route(HttpRoute route) {
        routes.add(route);
        return this;
    }

    public synchronized WebServer webSocket(WebSocketEndpoint endpoint) {
        endpoints.put(endpoint.path(), endpoint);
        return this;
    }

    public WebServerSettings settings() {
        return settings;
    }

    /** Binds the port. Refuses non-loopback binds unless the settings permit them. */
    public synchronized void start() throws InterruptedException {
        if (!settings.isPermitted()) {
            throw new IllegalStateException("refusing to bind " + settings.bindAddress()
                    + ": set web-server.allow-remote-bind: true to expose the editor beyond this machine");
        }
        if (running.get()) {
            return;
        }
        java.util.concurrent.ThreadFactory acceptorThreads = r -> new Thread(r, "UIForge-web-acceptor");
        java.util.concurrent.ThreadFactory workerThreads = r -> new Thread(r, "UIForge-web-worker");
        boss = new MultiThreadIoEventLoopGroup(1, acceptorThreads, NioIoHandler.newFactory());
        workers = new MultiThreadIoEventLoopGroup(2, workerThreads, NioIoHandler.newFactory());
        ServerBootstrap bootstrap = new ServerBootstrap()
                .group(boss, workers)
                .channel(NioServerSocketChannel.class)
                .option(ChannelOption.SO_BACKLOG, 64)
                .childOption(ChannelOption.TCP_NODELAY, true)
                .childHandler(new ChannelInitializer<SocketChannel>() {
                    @Override
                    protected void initChannel(SocketChannel ch) {
                        ch.pipeline()
                                .addLast(new ReadTimeoutHandler(60, TimeUnit.SECONDS))
                                .addLast(new HttpServerCodec())
                                .addLast(new HttpObjectAggregator(maxRequestBytes))
                                .addLast(new Dispatcher());
                    }
                });
        channel = bootstrap.bind(new InetSocketAddress(settings.bindAddress(), settings.port())).sync().channel();
        running.set(true);
        log.accept("web server listening on " + settings.bindAddress() + ":" + settings.port()
                + (settings.isLoopback() ? " (loopback only)" : " (REMOTE BIND ENABLED: put a TLS reverse proxy in front)"));
    }

    public synchronized void stop() {
        if (!running.getAndSet(false)) {
            return;
        }
        try {
            if (channel != null) {
                channel.close().syncUninterruptibly();
            }
        } finally {
            if (workers != null) {
                workers.shutdownGracefully(0, 2, TimeUnit.SECONDS);
            }
            if (boss != null) {
                boss.shutdownGracefully(0, 2, TimeUnit.SECONDS);
            }
        }
    }

    public boolean isRunning() {
        return running.get();
    }

    /** Actual bound port (useful when configured as 0 in tests). */
    public int port() {
        return channel == null ? settings.port() : ((InetSocketAddress) channel.localAddress()).getPort();
    }

    // --- dispatching -----------------------------------------------------------------------------------------------

    private final class Dispatcher extends SimpleChannelInboundHandler<Object> {

        @Override
        protected void channelRead0(ChannelHandlerContext ctx, Object msg) {
            if (msg instanceof FullHttpRequest req) {
                handleHttp(ctx, req);
            } else if (msg instanceof WebSocketFrame frame) {
                handleFrame(ctx, frame);
            }
        }

        private void handleHttp(ChannelHandlerContext ctx, FullHttpRequest req) {
            HttpRequest request = convert(ctx, req);
            WebSocketEndpoint endpoint;
            synchronized (WebServer.this) {
                endpoint = endpoints.get(request.path());
            }
            boolean upgrade = request.header("upgrade").map(v -> v.equalsIgnoreCase("websocket")).orElse(false);
            if (endpoint != null && upgrade) {
                Optional<Integer> refusal = endpoint.authorize(request);
                if (refusal.isPresent()) {
                    write(ctx, req, HttpResponse.text(refusal.get(), "websocket refused"));
                    return;
                }
                WsConnection conn = new WsConnection(ctx.channel(), endpoint);
                ctx.channel().attr(WS_CONN).set(conn);
                WebSocketServerProtocolConfig config = WebSocketServerProtocolConfig.newBuilder()
                        .websocketPath(request.path())
                        .checkStartsWith(false)
                        .maxFramePayloadLength(maxRequestBytes)
                        .allowExtensions(false)
                        .handleCloseFrames(true)
                        .build();
                ctx.pipeline().addBefore(ctx.name(), "uiforge-ws", new WebSocketServerProtocolHandler(config));
                ctx.pipeline().addBefore(ctx.name(), "uiforge-ws-open", new io.netty.channel.ChannelInboundHandlerAdapter() {
                    @Override
                    public void userEventTriggered(ChannelHandlerContext c, Object evt) {
                        if (evt instanceof WebSocketServerProtocolHandler.HandshakeComplete) {
                            endpoint.onOpen(conn, request);
                            c.pipeline().remove(this);
                        } else {
                            c.fireUserEventTriggered(evt);
                        }
                    }
                });
                ctx.fireChannelRead(req.retain());
                return;
            }
            HttpResponse response = null;
            try {
                for (HttpRoute route : routes) {
                    Optional<HttpResponse> r = route.handle(request);
                    if (r.isPresent()) {
                        response = r.get();
                        break;
                    }
                }
            } catch (RuntimeException e) {
                log.accept("route failed for " + request.method() + " " + request.path() + ": " + e);
                response = HttpResponse.text(500, "internal error");
            }
            if (response == null) {
                response = HttpResponse.notFound();
            }
            write(ctx, req, response);
        }

        private void handleFrame(ChannelHandlerContext ctx, WebSocketFrame frame) {
            WsConnection conn = ctx.channel().attr(WS_CONN).get();
            if (conn == null) {
                ctx.close();
                return;
            }
            if (frame instanceof TextWebSocketFrame text) {
                conn.endpoint.onText(conn, text.text());
            } else if (frame instanceof CloseWebSocketFrame) {
                ctx.close();
            }
            // binary, ping and pong frames are ignored (ping/pong handled by the protocol handler)
        }

        @Override
        public void channelInactive(ChannelHandlerContext ctx) {
            WsConnection conn = ctx.channel().attr(WS_CONN).getAndSet(null);
            if (conn != null) {
                conn.open = false;
                conn.endpoint.onClose(conn);
            }
            ctx.fireChannelInactive();
        }

        @Override
        public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
            if (!(cause instanceof java.io.IOException)) {
                log.accept("web connection error: " + cause);
            }
            ctx.close();
        }
    }

    private HttpRequest convert(ChannelHandlerContext ctx, FullHttpRequest req) {
        QueryStringDecoder decoder = new QueryStringDecoder(req.uri());
        Map<String, String> headers = new HashMap<>();
        for (Map.Entry<String, String> h : req.headers()) {
            headers.putIfAbsent(h.getKey().toLowerCase(Locale.ROOT), h.getValue());
        }
        byte[] body = new byte[req.content().readableBytes()];
        req.content().getBytes(req.content().readerIndex(), body);
        Map<String, List<String>> query = new HashMap<>();
        decoder.parameters().forEach((k, v) -> query.put(k, new ArrayList<>(v)));
        String path = decoder.path();
        try {
            path = java.net.URLDecoder.decode(path, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            // keep raw path; routes treat anything odd as not found
        }
        return new HttpRequest(req.method().name().toUpperCase(Locale.ROOT), path, query, headers, body,
                (InetSocketAddress) ctx.channel().remoteAddress());
    }

    private static void write(ChannelHandlerContext ctx, FullHttpRequest req, HttpResponse response) {
        FullHttpResponse out = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1,
                HttpResponseStatus.valueOf(response.status()), Unpooled.wrappedBuffer(response.body()));
        response.headers().forEach((k, v) -> out.headers().set(k, v));
        out.headers().set(HttpHeaderNames.CONTENT_LENGTH, response.body().length);
        out.headers().set("X-Content-Type-Options", "nosniff");
        out.headers().set("X-Frame-Options", "DENY");
        out.headers().set("Referrer-Policy", "no-referrer");
        out.headers().set("Cache-Control", response.headers().getOrDefault("Cache-Control", "no-store"));
        if (!response.headers().containsKey("Content-Security-Policy")) {
            out.headers().set("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'");
        }
        boolean keepAlive = io.netty.handler.codec.http.HttpUtil.isKeepAlive(req);
        if (keepAlive) {
            out.headers().set(HttpHeaderNames.CONNECTION, "keep-alive");
            ctx.writeAndFlush(out);
        } else {
            ctx.writeAndFlush(out).addListener(ChannelFutureListener.CLOSE);
        }
    }

    private static final class WsConnection implements WebSocketEndpoint.Connection {
        private final Channel channel;
        private final WebSocketEndpoint endpoint;
        private final String id = UUID.randomUUID().toString();
        private volatile boolean open = true;
        private volatile Object attachment;

        WsConnection(Channel channel, WebSocketEndpoint endpoint) {
            this.channel = channel;
            this.endpoint = endpoint;
        }

        @Override
        public void sendText(String text) {
            if (open) {
                channel.writeAndFlush(new TextWebSocketFrame(text));
            }
        }

        @Override
        public void close(int code, String reason) {
            if (open) {
                open = false;
                channel.writeAndFlush(new CloseWebSocketFrame(code, reason)).addListener(ChannelFutureListener.CLOSE);
            }
        }

        @Override
        public boolean isOpen() {
            return open && channel.isActive();
        }

        @Override
        public String id() {
            return id;
        }

        @Override
        public void attach(Object attachment) {
            this.attachment = attachment;
        }

        @Override
        public Object attachment() {
            return attachment;
        }
    }
}
