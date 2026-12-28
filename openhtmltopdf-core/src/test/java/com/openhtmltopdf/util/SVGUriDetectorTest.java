package com.openhtmltopdf.util;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import org.junit.Test;

public class SVGUriDetectorTest {

    @Test
    public void testSvgDataUris() {
        assertTrue(SVGUriDetector.isSvgUri("data:image/svg+xml,%3Csvg%3E%3C/svg%3E"));
        assertTrue(SVGUriDetector.isSvgUri("data:image/svg+xml;base64,PHN2Zz48L3N2Zz4="));
        assertTrue(SVGUriDetector.isSvgUri("data:image/svg+xml;utf8,<svg></svg>"));
        assertTrue(SVGUriDetector.isSvgUri("data:image/svg+xml;charset=utf-8;base64,PHN2Zz48L3N2Zz4="));
        assertTrue(SVGUriDetector.isSvgUri("DATA:IMAGE/SVG+XML,%3Csvg%3E%3C/svg%3E"));

        // White space after the media type is not part of it.
        assertTrue(SVGUriDetector.isSvgUri("data:image/svg+xml ;charset=utf-8,%3Csvg%3E%3C/svg%3E"));
        assertTrue(SVGUriDetector.isSvgUri("data:image/svg+xml ,%3Csvg%3E%3C/svg%3E"));

        assertFalse(SVGUriDetector.isSvgUri("data:image/png;base64,iVBORw0KGgo="));
        // A longer media type that merely starts with image/svg+xml is not SVG.
        assertFalse(SVGUriDetector.isSvgUri("data:image/svg+xmlfoo,PHN2Zz4="));
        assertFalse(SVGUriDetector.isSvgUri("data:image/svg+xml-evil,xyz"));
        assertFalse(SVGUriDetector.isSvgUri("data:image/svg+xml foo,xyz"));
        // A media type is not a media type without the comma that ends it.
        assertFalse(SVGUriDetector.isSvgUri("data:image/svg+xml"));
    }

    @Test
    public void testSvgFileUris() {
        assertTrue(SVGUriDetector.isSvgUri("logo.svg"));
        assertTrue(SVGUriDetector.isSvgUri("/images/logo.SVG"));
        assertTrue(SVGUriDetector.isSvgUri("https://example.com/logo.svg?v=2"));
        assertTrue(SVGUriDetector.isSvgUri("https://example.com/logo.svg#icon"));

        assertFalse(SVGUriDetector.isSvgUri("logo.png"));
        assertFalse(SVGUriDetector.isSvgUri("https://example.com/svg/logo.png"));
        assertFalse(SVGUriDetector.isSvgUri(null));
    }

    private static String repeat(char c, int count) {
        char[] chars = new char[count];
        Arrays.fill(chars, c);
        return new String(chars);
    }

    private static boolean looksLikeSvg(String content) {
        return SVGUriDetector.looksLikeSvgContent(content.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void testContentSniffing() {
        assertTrue(looksLikeSvg("<svg xmlns='http://www.w3.org/2000/svg'/>"));
        assertTrue(looksLikeSvg("  \n<?xml version='1.0'?>\n<svg/>"));
        assertTrue(looksLikeSvg("﻿<svg/>"));
        assertTrue(looksLikeSvg("<!-- a comment --><s:svg xmlns:s='http://www.w3.org/2000/svg'/>"));

        // The namespace of the usual prefix is declared past the part that is looked at.
        assertTrue(looksLikeSvg("<svg:svg id='" + repeat('x', 1024) +
                "' xmlns:svg='http://www.w3.org/2000/svg'/>"));
        // The part that is looked at, 1024 bytes, ends right after "<svg".
        assertTrue(looksLikeSvg("<!--" + repeat('x', 1013) + "--><svg xmlns='http://www.w3.org/2000/svg'/>"));

        assertFalse(looksLikeSvg("<html><body>not an image</body></html>"));
        // An element whose name merely starts with svg is not an svg element.
        assertFalse(looksLikeSvg("<svgfoo>hi</svgfoo>"));
        assertFalse(looksLikeSvg("PNG\r\n"));
        assertFalse(looksLikeSvg(""));
        assertFalse(SVGUriDetector.looksLikeSvgContent(null));
    }
}
