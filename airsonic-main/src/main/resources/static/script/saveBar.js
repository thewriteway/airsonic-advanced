/*
 * The save bars of the settings pages (settingsHeader.html, fragment save).
 *
 * A form has one save bar, which stays in view while the form is scrolled. It tells which sections
 * have unsaved changes, marks their headings, and saves or undoes all of them. page.js attaches the
 * bars once a page is set up, so what the page's own script fills in does not count as a change.
 */
(function () {
    "use strict";

    var IGNORED_TYPES = ["submit", "button", "reset", "image"];

    function fieldsOf(form) {
        // fields without a name are never submitted
        return Array.from(form.elements).filter(function (field) {
            return field.name && "value" in field && IGNORED_TYPES.indexOf(field.type) === -1;
        });
    }

    function read(field) {
        if (field.type === "checkbox" || field.type === "radio") {
            return String(field.checked);
        }
        if (field.type === "select-multiple") {
            return JSON.stringify(Array.from(field.selectedOptions, function (option) {
                return option.value;
            }));
        }
        return field.value;
    }

    function write(field, value) {
        if (field.type === "checkbox" || field.type === "radio") {
            field.checked = value === "true";
        } else if (field.type === "select-multiple") {
            var selected = JSON.parse(value);
            Array.from(field.options).forEach(function (option) {
                option.selected = selected.indexOf(option.value) !== -1;
            });
        } else {
            field.value = value;
        }
    }

    /** The heading of the section a field is in: the closed part of the page around it, or the last h2 before it. */
    function headingOf(root, field) {
        var part = field.closest("details.settings-more");
        if (part && root.contains(part)) {
            return part.querySelector("summary");
        }
        return Array.from(root.querySelectorAll("h2")).filter(function (heading) {
            return heading.compareDocumentPosition(field) & Node.DOCUMENT_POSITION_FOLLOWING;
        }).pop() || null;
    }

    function SaveBar(root, element) {
        this.root = root;
        this.element = element;
        this.text = element.querySelector(".save-bar-text");
        this.save = element.querySelector("input[type=submit]");
        this.undo = element.querySelector("button");
        this.form = this.save.form;
        this.saved = new Map(fieldsOf(this.form).map(function (field) {
            return [field, read(field)];
        }));
        this.marked = [];
        this.sections = [];
        this.changed = false;
    }

    SaveBar.prototype.changedFields = function () {
        return Array.from(this.saved.keys()).filter(function (field) {
            return read(field) !== this.saved.get(field);
        }, this);
    };

    SaveBar.prototype.update = function () {
        var fields = this.changedFields();
        var headings = Array.from(new Set(fields.map(function (field) {
            return headingOf(this.root, field);
        }, this))).filter(Boolean);
        var labels = this.element.dataset;

        this.marked.forEach(function (heading) {
            heading.removeAttribute("data-changed");
        });
        this.sections = headings.map(function (heading) {
            return heading.textContent.trim();
        });
        headings.forEach(function (heading) {
            heading.setAttribute("data-changed", labels.mark);
        });
        this.marked = headings;
        this.changed = fields.length > 0;

        // a form shown again with errors holds what was entered, none of which is saved
        var unsaved = this.changed || labels.errors === "true";
        var text = !unsaved ? labels.none : headings.length > 0 ? labels.changed.replace("{0}", this.sections.join(", ")) : labels.unsaved;
        if (this.text.textContent !== text) {
            this.text.textContent = text;
        }
        this.element.classList.toggle("save-bar-unsaved", unsaved);
        this.save.disabled = !unsaved;
        this.undo.hidden = !this.changed;
    };

    SaveBar.prototype.restore = function () {
        this.saved.forEach(function (value, field) {
            if (read(field) !== value) {
                write(field, value);
            }
        });
    };

    SaveBar.prototype.undoChanges = function () {
        var fields = this.changedFields();
        this.restore();
        // the page may show or hide other fields depending on these, and even change them
        fields.forEach(function (field) {
            field.dispatchEvent(new Event("change", {bubbles: true}));
        });
        this.restore();
        this.update();
    };

    function attach(page) {
        var bars = page.findAll(".save-bar").map(function (element) {
            return new SaveBar(page.root, element);
        });
        if (bars.length === 0) {
            return;
        }

        function update() {
            // after the actions of the page, which are only called once the event reaches the document
            page.setTimeout(function () {
                bars.forEach(function (bar) {
                    bar.update();
                });
            }, 0);
        }

        page.listen(page.root, "input", update);
        page.listen(page.root, "change", update);

        // submitting one form loads the page again, without what was changed in the others
        var confirmed = null;
        page.listen(page.root, "submit", function (event) {
            var form = event.target;
            var submitter = event.submitter;
            var lost = bars.filter(function (bar) {
                return bar.form !== form && bar.changed;
            });
            if (lost.length === 0 || confirmed === form || form.getAttribute("method") === "dialog") {
                confirmed = null;
                return;
            }
            event.preventDefault();
            event.stopImmediatePropagation();
            var sections = lost.flatMap(function (bar) {
                return bar.sections;
            });
            window.Page.confirm(lost[0].element.dataset.lost.replace("{0}", sections.join(", "))).then(function (ok) {
                if (ok) {
                    confirmed = form;
                    form.requestSubmit(submitter);
                }
            });
        }, true);

        bars.forEach(function (bar) {
            page.listen(bar.undo, "click", function () {
                bar.undoChanges();
            });
            bar.update();
        });
    }

    window.SaveBars = {attach: attach};
})();
