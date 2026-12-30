/*
 * Lists of short values as chips (chipList.html): each value can be removed, and others are typed
 * into a box. The text field behind the chips is what the form submits, so it is always up to date.
 * page.js attaches the lists once a page is set up.
 */
(function () {
    "use strict";

    function unique(values, keyOf) {
        var seen = new Set();
        return values.filter(function (value) {
            var key = keyOf(value);
            return value && !seen.has(key) && seen.add(key);
        });
    }

    function same(value) {
        return value;
    }

    function splitWords(text) {
        return unique(text.split(/[\s,;]+/), function (word) {
            return word.toLowerCase();
        });
    }

    /** The same rules as StringUtil.split on the server: values with spaces are in quotes. */
    function splitNames(text) {
        var names = Array.from(text.matchAll(/"([^"]*)"|([^ \t\n\v\f\r]+)/g), function (match) {
            return (match[1] !== undefined ? match[1] : match[2]).replaceAll('"', "").trim();
        });
        return unique(names, same);
    }

    /*
     * The kinds of lists (data-kind). parse reads the text field and typed what was typed into the
     * box, join is the opposite of parse, and separators are the keys that finish a value.
     */
    var KINDS = {
        types: {
            parse: function (text) {
                return unique(text.toLowerCase().split(/[\s,;]+/).map(function (type) {
                    return type.replace(/^\*?\.+/, "");
                }), same);
            },
            separators: [" ", ",", ";"]
        },
        words: {
            parse: splitWords,
            separators: [" ", ",", ";"]
        },
        names: {
            parse: splitNames,
            typed: function (text) {
                // spaces belong to the name, unless quotes say otherwise
                return !text.includes('"') ? [text.trim()].filter(Boolean) : splitNames(text);
            },
            join: function (names) {
                return names.map(function (name) {
                    return /\s/.test(name) ? '"' + name + '"' : name;
                }).join(" ");
            },
            separators: []
        }
    };

    function join(kind, values) {
        return kind.join ? kind.join(values) : values.join(" ");
    }

    function ChipList(root) {
        this.root = root;
        this.kind = KINDS[root.dataset.kind];
        this.chips = root.querySelector(".chips");
        this.empty = root.querySelector(".chip-empty");
        this.field = root.querySelector(".chip-text");
        this.add = root.querySelector(".chip-add");
        this.input = this.add.querySelector("input");
    }

    function listOf(element) {
        return new ChipList(element.closest(".chip-list"));
    }

    ChipList.prototype.values = function () {
        return Array.from(this.chips.children, function (chip) {
            return chip.dataset.value;
        });
    };

    ChipList.prototype.typed = function () {
        return (this.kind.typed || this.kind.parse)(this.input.value);
    };

    /** The values together with others, each only once. */
    ChipList.prototype.valuesWith = function (others) {
        return this.kind.parse(join(this.kind, this.values().concat(others)));
    };

    ChipList.prototype.show = function (values) {
        var label = this.root.dataset.remove;
        this.chips.replaceChildren(...values.map(function (value) {
            var chip = document.createElement("li");
            chip.dataset.value = value;
            chip.append(value);
            var remove = document.createElement("button");
            remove.type = "button";
            remove.title = label.replace("{0}", function () {
                return value;
            });
            remove.setAttribute("aria-label", remove.title);
            remove.dataset.onClick = "removeChip";
            remove.append(window.Icons.svg("x"));
            chip.append(remove);
            return chip;
        }));
        this.empty.hidden = values.length > 0;
    };

    /** What is still in the box counts too, so that saving never loses it. */
    ChipList.prototype.store = function () {
        this.field.value = join(this.kind, this.valuesWith(this.typed()));
        this.field.dispatchEvent(new Event("input", {bubbles: true}));
    };

    ChipList.prototype.showText = function (asText) {
        this.field.hidden = !asText;
        this.chips.hidden = asText;
        this.add.hidden = asText;
        if (asText) {
            this.empty.hidden = true;
        } else {
            this.show(this.kind.parse(this.field.value));
        }
    };

    function addChips(element) {
        var list = listOf(element);
        var added = list.typed();
        if (added.length > 0) {
            list.show(list.valuesWith(added));
            Array.from(list.chips.children).forEach(function (chip) {
                chip.classList.toggle("chip-added", added.includes(chip.dataset.value));
            });
        }
        list.input.value = "";
        list.store();
        list.input.focus();
    }

    var ACTIONS = {
        addChips: addChips,
        chipInput: function (input) {
            listOf(input).store();
        },
        chipKey: function (input, event) {
            var separator = listOf(input).kind.separators.includes(event.key);
            if (!event.isComposing && (separator || (event.key === "Enter" && input.value.trim()))) {
                addChips(input);
                return false;
            }
        },
        removeChip: function (button) {
            var list = listOf(button);
            var chip = button.closest("li");
            var next = chip.nextElementSibling || chip.previousElementSibling;
            chip.remove();
            list.store();
            list.empty.hidden = list.chips.children.length > 0;
            (next ? next.querySelector("button") : list.input).focus();
        },
        toggleChipText: function (link) {
            var list = listOf(link);
            var asText = list.field.hidden;
            list.input.value = "";
            list.showText(asText);
            link.textContent = asText ? link.dataset.chips : link.dataset.text;
            if (asText) {
                list.field.focus();
            }
        },
        /** The text field got another value: by hand, from the defaults or by undoing changes. */
        showChangedChips: function (field) {
            if (field.hidden) {
                var list = listOf(field);
                list.input.value = "";
                list.show(list.kind.parse(field.value));
            }
        },
        restoreChips: function (link) {
            var list = listOf(link);
            list.input.value = "";
            list.field.value = list.root.dataset.defaults;
            list.field.dispatchEvent(new Event("change", {bubbles: true}));
        }
    };

    function attach(page) {
        var roots = page.findAll(".chip-list");
        if (roots.length === 0) {
            return;
        }
        page.actions(ACTIONS);
        roots.forEach(function (root) {
            root.querySelector(".chip-tools").hidden = false;
            new ChipList(root).showText(false);
        });
    }

    window.ChipLists = {attach: attach};
})();
