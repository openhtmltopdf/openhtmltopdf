package com.openhtmltopdf.render.displaylist;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public abstract class DisplayListContainer {
	public static class DisplayListPageContainer {
		private List<DisplayListOperation> ops = null;
		private List<DisplayListPageContainer> shadowPages = null;
		private final DisplayListPageContainer basePage;
		private final PageBudget budget;
		
		public DisplayListPageContainer(DisplayListPageContainer basePage) {
		    this(basePage, null);
		}

		DisplayListPageContainer(DisplayListPageContainer basePage, PageBudget budget) {
		    this.basePage = basePage;
		    this.budget = budget;
		}
		
		public boolean isShadowPage() {
		    return this.basePage != null;
		}
		
		private DisplayListPageContainer getBasePage() {
		    return this.basePage;
		}
		
		public void addOp(DisplayListOperation dlo) {
			if (this.ops == null) {
				this.ops = new ArrayList<>();
			}
			this.ops.add(dlo);
		}
		
		private void addShadowsUntil(int shadow) {
		    for (int i = this.shadowPages.size(); i <= shadow; i++) {
		        if (this.budget != null) {
		            this.budget.addShadowPage();
		        }
		        this.shadowPages.add(new DisplayListPageContainer(this));
		    }
		}
		
		public DisplayListPageContainer getShadowPage(int shadowNumber) {
		    if (this.isShadowPage()) {
		        return this.getBasePage().getShadowPage(shadowNumber);
		    }
		    
		    if (this.shadowPages == null) {
		        this.shadowPages = new ArrayList<>();
		    }
		    addShadowsUntil(shadowNumber);
		    
		    return this.shadowPages.get(shadowNumber);
		}
		
		public List<DisplayListPageContainer> shadowPages() {
		    if (this.isShadowPage()) {
		        return this.basePage.shadowPages();
		    }

		    return this.shadowPages == null ? Collections.emptyList() : this.shadowPages;
		}
		
		public List<DisplayListOperation> getOperations() {
			return this.ops == null ? Collections.emptyList() : this.ops;
		}
	}
	
	/**
	 * Counts the shadow pages of all base pages of a document, so together with
	 * the base pages they stay within RenderLimits.getMaxPageCount().
	 */
	static class PageBudget {
	    private long pageCount;

	    PageBudget(int basePages) {
	        this.pageCount = basePages;
	    }

	    void addShadowPage() {
	        PagedBoxCollector.checkPageLimit(++pageCount);
	    }
	}

	public abstract DisplayListPageContainer getPageInstructions(int pg);
	public abstract int getMinPage();
	public abstract int getMaxPage();
}
