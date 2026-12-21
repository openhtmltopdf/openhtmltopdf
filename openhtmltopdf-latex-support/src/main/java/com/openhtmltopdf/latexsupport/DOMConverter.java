package com.openhtmltopdf.latexsupport;

import java.io.IOException;
import java.util.logging.Level;

import org.w3c.dom.Element;

import com.openhtmltopdf.util.LogMessageId;
import com.openhtmltopdf.util.XRLog;

import uk.ac.ed.ph.snuggletex.DOMOutputOptions;
import uk.ac.ed.ph.snuggletex.SnuggleEngine;
import uk.ac.ed.ph.snuggletex.SnuggleInput;
import uk.ac.ed.ph.snuggletex.SnuggleSession;
import uk.ac.ed.ph.snuggletex.utilities.StylesheetManager;

class DOMConverter {
	private StylesheetManager stylesheetManager = new StylesheetManager();

	void convert(Element latexElement) throws IOException {
		String rawInputLaTeX = latexElement.getTextContent();
		String inputLaTeX = rawInputLaTeX.replaceAll("(\r\n|\r|\n)", "\n");

		SnuggleEngine engine = createSnuggleEngine();
		String refusal = LaTeXLimits.check(inputLaTeX, engine);
		if (refusal != null) {
			// SnuggleTeX would not finish or would overflow the stack; leave the element empty.
			notRendered(latexElement, refusal);
			return;
		}

		SnuggleSession session = engine.createSession();
		SnuggleInput input = new SnuggleInput(inputLaTeX, "LaTeX Element");

		try {
			session.parseInput(input);
		} catch (StackOverflowError e) {
			// A last resort for nesting the check above did not see; SnuggleTeX holds
			// nothing but its own session, which is dropped.
			notRendered(latexElement, "nested too deeply for the parser");
			return;
		} catch (Exception e) {
			throw new IOException("Error while parsing: " + rawInputLaTeX + ": " + e.getMessage(), e);
		}

		clear(latexElement);

		DOMOutputOptions options = new DOMOutputOptions();
		options.setErrorOutputOptions(DOMOutputOptions.ErrorOutputOptions.XHTML);
		try {
			session.buildDOMSubtree(latexElement, options);
		} catch (StackOverflowError e) {
			notRendered(latexElement, "nested too deeply to build");
		} catch (Exception e) {
			throw new IOException("Error while building DOM for: " + rawInputLaTeX + ": " + e.getMessage(), e);
		}
	}

	private static void notRendered(Element latexElement, String reason) {
		XRLog.log(Level.WARNING, LogMessageId.LogMessageId1Param.GENERAL_MESSAGE, "LaTeX not rendered: " + reason);
		clear(latexElement);
	}

	private static void clear(Element latexElement) {
		while (latexElement.getChildNodes().getLength() != 0)
			latexElement.removeChild(latexElement.getFirstChild());
	}

	private StylesheetManager getStylesheetManager() {
		return stylesheetManager;
	}

	private SnuggleEngine createSnuggleEngine() {
		return new SnuggleEngine(getStylesheetManager());
	}
}
