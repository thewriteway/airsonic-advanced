package org.airsonic.player.security;

import org.airsonic.player.service.JWTSecurityService;
import org.airsonic.player.service.SecurityService;
import org.airsonic.player.service.SettingsService;
import org.airsonic.player.service.sonos.SonosLinkSecurityInterceptor.SonosJWTVerification;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.event.AbstractAuthenticationFailureEvent;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.authentication.builders.AuthenticationManagerBuilder;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.DefaultSecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.WebAuthenticationDetails;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.context.request.async.WebAsyncManagerIntegrationFilter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestHeaderRequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import jakarta.servlet.http.HttpServletRequest;

import java.util.Collections;

@Configuration
@EnableWebSecurity
public class GlobalSecurityConfig {

    private static final Logger LOG = LoggerFactory.getLogger(GlobalSecurityConfig.class);

    private static final String LOGIN_URL = "/login";
    private static final String SETTINGS_ROLE = "SETTINGS";
    private static final String SHARE_ROLE = "SHARE";
    static final String FAILURE_URL = LOGIN_URL + "?error";

    @Autowired
    private CsrfSecurityRequestMatcher csrfSecurityRequestMatcher;

    @Autowired
    private SecurityService securityService;

    @Autowired
    private SettingsService settingsService;

    @Autowired
    private MultipleCredsMatchingAuthenticationProvider multipleCredsProvider;

    @Autowired
    private SonosJWTVerification sonosJwtVerification;

    @EventListener
    public void loginFailureListener(AbstractAuthenticationFailureEvent event) {
        if (event.getSource() instanceof AbstractAuthenticationToken token
                && token.getDetails() instanceof WebAuthenticationDetails details) {
            LOG.info("Login failed from [{}]", details.getRemoteAddress());
        }
    }

    @Autowired
    public void configureGlobal(AuthenticationManagerBuilder auth) throws Exception {
        if (settingsService.isLdapEnabled()) {
            auth.ldapAuthentication()
                    .contextSource()
                        .managerDn(settingsService.getLdapManagerDn())
                        .managerPassword(settingsService.getLdapManagerPassword())
                        .url(settingsService.getLdapUrl())
                    .and()
                    .userSearchFilter(settingsService.getLdapSearchFilter())
                    .userDetailsContextMapper(new CustomUserDetailsContextMapper())
                    .ldapAuthoritiesPopulator(new CustomLDAPAuthenticatorPostProcessor.CustomLDAPAuthoritiesPopulator())
                    .addObjectPostProcessor(new CustomLDAPAuthenticatorPostProcessor(securityService, settingsService));
        }
        String jwtKey = settingsService.getJWTKey();
        if (StringUtils.isBlank(jwtKey)) {
            LOG.warn("Generating new jwt key");
            jwtKey = JWTSecurityService.generateKey();
            settingsService.setJWTKey(jwtKey);
            settingsService.save();
        }
        JWTAuthenticationProvider jwtAuth = new JWTAuthenticationProvider(jwtKey);
        jwtAuth.addAdditionalCheck("/ws/Sonos", sonosJwtVerification);
        auth.authenticationProvider(jwtAuth);
        auth.authenticationProvider(multipleCredsProvider);
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration authenticationConfiguration) throws Exception {
        return authenticationConfiguration.getAuthenticationManager();
    }

    // java:S4502: CSRF protection is not disabled; CsrfSecurityRequestMatcher enforces it for all
    // state-changing requests and only exempts endpoints authenticated without cookies (Subsonic
    // REST API, STOMP-protected websockets). java:S5876: this chain is stateless (JWT in the URL,
    // SessionCreationPolicy.STATELESS), so no authenticated state is ever stored in the HTTP
    // session and session fixation does not apply; rotating ids here would race with the
    // cookie-based web session during parallel streaming requests.
    @SuppressWarnings({"java:S4502", "java:S5876"})
    @Bean
    @Order(1)
    public DefaultSecurityFilterChain extSecurityFilterChain(HttpSecurity http, AuthenticationManager authenticationManager) {

        http = http.addFilter(new WebAsyncManagerIntegrationFilter());
        http = http.addFilterBefore(
            new JWTRequestParameterProcessingFilter(
                authenticationManager,
                FAILURE_URL)
            , UsernamePasswordAuthenticationFilter.class);

        http
                .securityMatcher("/ext/**")
                .cors((cors) -> cors.configurationSource(corsConfigurationSource()))
                .csrf((csrf) -> csrf
                        .requireCsrfProtectionMatcher(csrfSecurityRequestMatcher))
                .headers(header -> header.frameOptions(fp -> fp.sameOrigin()))
                .authorizeHttpRequests((authorize) -> authorize
                        .requestMatchers("/ext/stream/**", "/ext/coverArt*", "/ext/share/**", "/ext/hls/**",
                                "/ext/captions**")
                        .hasAnyRole("TEMP", "USER")
                        .anyRequest().authenticated())
                .sessionManagement(manager -> manager.sessionCreationPolicy(SessionCreationPolicy.STATELESS)
                        .sessionFixation().none())
                .exceptionHandling(Customizer.withDefaults())
                .securityContext(Customizer.withDefaults())
                .requestCache(Customizer.withDefaults())
                .anonymous(Customizer.withDefaults())
                .servletApi(Customizer.withDefaults());
        return http.build();
    }

    // java:S4502: CSRF protection stays enabled for browser-facing endpoints;
    // CsrfSecurityRequestMatcher only exempts the Subsonic REST API (authenticated per request,
    // not by cookies) and the Sonos SOAP endpoint, which external Sonos devices call without a
    // browser session and which cannot supply a CSRF token.
    @SuppressWarnings("java:S4502")
    @Bean
    @Order(2)
    public DefaultSecurityFilterChain webSecurityFilterChain(HttpSecurity http, AuthenticationManager authenticationManager) {

        RESTRequestParameterProcessingFilter restAuthenticationFilter = new RESTRequestParameterProcessingFilter();
        restAuthenticationFilter.setAuthenticationManager(authenticationManager);

        // Try to load the 'remember me' key.
        //
        // Note that using a fixed key compromises security as perfect
        // forward secrecy is not guaranteed anymore.
        //
        // An external entity can then re-use our authentication cookies before
        // the expiration time, or even, given enough time, recover the password
        // from the MD5 hash.
        //
        // A null key means an ephemeral key is autogenerated
        String rememberMeKey = settingsService.getRememberMeKey();
        if (rememberMeKey != null) {
            LOG.info("Using a fixed 'remember me' key from properties, this is insecure.");
        }

        http
            .cors((cors) -> cors.configurationSource(corsConfigurationSource()))
            //.addFilterBefore(restAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
            .httpBasic(Customizer.withDefaults())
            .addFilterAfter(restAuthenticationFilter, BasicAuthenticationFilter.class)
            .csrf(csrf -> csrf.ignoringRequestMatchers("/ws/Sonos/**").requireCsrfProtectionMatcher(csrfSecurityRequestMatcher))
            .headers(header -> header.frameOptions(fo -> fo.sameOrigin()))
            .authorizeHttpRequests((authorize) -> authorize.requestMatchers("/recover*", "/accessDenied*", "/style/**", "/icons/**", "/flash/**", "/script/**",
                    LOGIN_URL, "/error", "/sonos/**", "/sonoslink/**", "/ws/Sonos/**",
                    "/rest/getOpenSubsonicExtensions*").permitAll()
                    // "*" stops at the next slash, so "/**" is needed to cover sub-paths such as /databaseSettings/export
                    .requestMatchers("/personalSettings*/**", "/playerSettings*/**", "/shareSettings*/**",
                            "/credentialsSettings*/**", "/columnSettings*/**", "/serviceSettings*/**", "/pictureSettings*/**").hasRole(SETTINGS_ROLE)
                    // every other settings page is for administrators, including ones added later
                    .requestMatchers("/*Settings*/**", "/rest/startScan*", "/actuator/**").hasRole("ADMIN")
                    .requestMatchers("/deletePlaylist*", "/savePlaylist*").hasRole("PLAYLIST").requestMatchers("/download*").hasRole("DOWNLOAD")
                    .requestMatchers("/upload*").hasRole("UPLOAD").requestMatchers("/createShare*").hasRole(SHARE_ROLE)
                    // the page also has the upload form, but only those who may share change shares
                    .requestMatchers(HttpMethod.POST, "/shares*").hasAnyRole(SHARE_ROLE, SETTINGS_ROLE)
                    .requestMatchers("/shares*").hasAnyRole(SHARE_ROLE, SETTINGS_ROLE, "UPLOAD")
                    .requestMatchers("/changeCoverArt*", "/editTags*", "/editMediaDir*").hasRole("COVERART").requestMatchers("/setMusicFileInfo*").hasRole("COMMENT")
                    .requestMatchers("/podcastReceiverAdmin*", "/podcastEpisodes*").hasRole("PODCAST")
                    .requestMatchers("/**").hasRole("USER").anyRequest().authenticated())
            // Unauthenticated requests otherwise get the Basic challenge unless they accept text/html,
            // so an expired session made the browser pop up its own sign-in dialog. Shell page loads
            // are sent to the login form instead (the shell leaves for it), and other requests from
            // the web UI get a plain 401. Entries added here are consulted before the defaults.
            .exceptionHandling(handling -> handling
                    .defaultAuthenticationEntryPointFor(new LoginUrlAuthenticationEntryPoint(LOGIN_URL),
                            new RequestHeaderRequestMatcher("X-Airsonic-Shell"))
                    .defaultAuthenticationEntryPointFor(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED),
                            new OrRequestMatcher(
                                    new RequestHeaderRequestMatcher("X-Requested-With", "XMLHttpRequest"),
                                    PathPatternRequestMatcher.withDefaults().matcher("/websocket/**"),
                                    GlobalSecurityConfig::isSameOriginSubresource)))
            .formLogin((login) -> login
                    .loginPage(LOGIN_URL)
                    .permitAll()
                    .defaultSuccessUrl("/index", true)
                    .failureUrl(FAILURE_URL)
                    .usernameParameter("j_username")
                    .passwordParameter("j_password"))
                .sessionManagement(manager -> manager.sessionFixation().changeSessionId())
            .logout((logout) -> logout
                .deleteCookies("JSESSIONID", "XSRF-TOKEN")
                .clearAuthentication(true)
                .invalidateHttpSession(true)
                .logoutSuccessUrl(LOGIN_URL + "?logout"))
            .rememberMe((rememberMe) -> rememberMe
                .key(rememberMeKey)
                .userDetailsService(securityService));
        return http.build();
    }

    // Fetch metadata headers are only sent to secure origins (HTTPS or localhost), so this misses
    // plain-HTTP installs; the other matchers cover the web UI's own background requests there
    private static boolean isSameOriginSubresource(HttpServletRequest request) {
        return "same-origin".equals(request.getHeader("Sec-Fetch-Site"))
                && !"navigate".equals(request.getHeader("Sec-Fetch-Mode"));
    }

    /*
    @Bean(name = "mvcHandlerMappingIntrospector")
    public HandlerMappingIntrospector mvcHandlerMappingIntrospector() {
        return new HandlerMappingIntrospector();
    }
    */

    // java:S5122: the wildcard origin is deliberate and limited to the streaming and Subsonic
    // REST endpoints below, which external players (Chromecast receivers, Subsonic apps) fetch
    // cross-origin. They authenticate per request via JWT or API token, never via cookies, and
    // allowCredentials remains false, so a wildcard origin exposes nothing to a foreign site.
    @SuppressWarnings("java:S5122")
    CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(Collections.singletonList("*"));
        configuration.setAllowedMethods(Collections.singletonList("*"));
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/rest/**", configuration);
        source.registerCorsConfiguration("/stream/**", configuration);
        source.registerCorsConfiguration("/hls/**", configuration);
        source.registerCorsConfiguration("/hls**", configuration);
        source.registerCorsConfiguration("/captions**", configuration);
        source.registerCorsConfiguration("/ext/stream/**", configuration);
        source.registerCorsConfiguration("/ext/hls/**", configuration);
        source.registerCorsConfiguration("/ext/hls**", configuration);
        source.registerCorsConfiguration("/ext/captions**", configuration);
        return source;
    }
}
