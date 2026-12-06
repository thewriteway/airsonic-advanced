package org.airsonic.player.controller;

import org.airsonic.player.util.StringUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Spring MVC Controller that serves the login page.
 */
@Controller
@RequestMapping({"/accessDenied", "/accessDenied.view"})
public class AccessDeniedController {

    private static final Logger LOG = LoggerFactory.getLogger(AccessDeniedController.class);

    @GetMapping
    public ModelAndView accessDenied(HttpServletRequest request, HttpServletResponse response) {
        String safeRemoteAddr = StringUtil.sanitizeForLog(request.getRemoteAddr());
        String safeRequestUrl = StringUtil.sanitizeForLog(request.getRequestURL());
        LOG.info("The IP {} tried to access the forbidden url {}.", safeRemoteAddr, safeRequestUrl);
        return new ModelAndView("accessDenied");
    }


}
