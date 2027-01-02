/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.netbeans.modules.java.hints.suggestions;

import com.sun.source.tree.ClassTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.ModifiersTree;
import com.sun.source.tree.StatementTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.Tree.Kind;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreePath;
import com.sun.source.util.Trees;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.prefs.Preferences;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.VariableElement;
import org.netbeans.api.java.source.CompilationInfo;
import org.netbeans.api.java.source.GeneratorUtilities;
import org.netbeans.api.java.source.TreeMaker;
import org.netbeans.api.java.source.TreeUtilities;
import org.netbeans.api.java.source.WorkingCopy;
import org.netbeans.modules.java.editor.codegen.EqualsHashCodeGenerator;
import org.netbeans.modules.java.editor.codegen.ToStringGenerator;
import org.netbeans.spi.editor.hints.ErrorDescription;
import org.netbeans.spi.editor.hints.Severity;
import org.netbeans.spi.java.hints.BooleanOption;
import org.netbeans.spi.java.hints.ErrorDescriptionFactory;
import org.netbeans.spi.java.hints.Hint;
import org.netbeans.spi.java.hints.HintContext;
import org.netbeans.spi.java.hints.JavaFix;
import org.netbeans.spi.java.hints.TriggerTreeKind;
import org.netbeans.spi.java.hints.UseOptions;
import org.openide.util.NbBundle;
import org.openide.util.NbBundle.Messages;

/**
 * Suggests converting a record declaration into a class.
 * <p>
 * The record components become {@code private final} fields, the record's
 * implicit finality is preserved by a {@code final} class modifier, and an
 * explicit canonical constructor is generated when the record does not
 * declare one.
 * <p>
 * A record without explicit implementations of {@code equals()},
 * {@code hashCode()} and {@code toString()} gets them from
 * {@code java.lang.Record} based on its components, while a class would
 * fall back to {@code Object}'s identity semantics. By default the
 * conversion therefore regenerates the missing methods over the components
 * with the same generators as the Generate actions; methods the record
 * declares explicitly are kept as is. The
 * {@link #OPTION_GENERATE_OBJECT_METHODS} option can turn the generation
 * off.
 *
 * @author mbien
 */
public class RecordToClass {

    @BooleanOption(
        displayName = "#OPT_RecordToClass_GenerateObjectMethods",
        tooltip = "#DESC_RecordToClass_GenerateObjectMethods",
        defaultValue = true
    )
    public static final String OPTION_GENERATE_OBJECT_METHODS = "recordtoclass.generate.object.methods"; //NOI18N

    @Hint(
        displayName = "#DN_convertRecordToClass",
        description = "#DESC_convertRecordToClass",
        category = "class_structure",
        hintKind = Hint.Kind.INSPECTION,
        severity = Severity.HINT,
        minSourceVersion = "14",
        suppressWarnings = "RecordToClass"
    )
    @Messages({
        "DN_convertRecordToClass=Convert Record to Class",
        "DESC_convertRecordToClass=Reports records which can be converted to classes. The record components become private final fields, the canonical constructor is made explicit and the remaining members stay in the body.",
        "MSG_RecordToClass=Record {0} can be converted to a class",
        "FIX_ConvertRecordToClass=Convert record {0} to a class"
    })
    @TriggerTreeKind(Kind.RECORD)
    @UseOptions(OPTION_GENERATE_OBJECT_METHODS)
    public static ErrorDescription convertRecordToClass(HintContext context) {
        if (testRecordMayBeClass(context.getInfo().getTrees(), context.getPath())) {
            ClassTree rec = (ClassTree) context.getPath().getLeaf();
            return ErrorDescriptionFactory.forName(context, rec, NbBundle.getMessage(RecordToClass.class, "MSG_RecordToClass", rec.getSimpleName()), //NOI18N
                    new ConvertRecordToClassFix(context.getInfo(), context.getPath(),
                            NbBundle.getMessage(RecordToClass.class, "FIX_ConvertRecordToClass", rec.getSimpleName()), //NOI18N
                            context.getPreferences()).toEditorFix());
        }
        return null;
    }

    private static boolean testRecordMayBeClass(Trees trees, TreePath path) {
        // a class may be top level or a member of another class,
        // but not a local or anonymous class
        if (path.getParentPath() == null) {
            return false;
        }
        Tree parent = path.getParentPath().getLeaf();
        if (parent.getKind() != Kind.COMPILATION_UNIT && !TreeUtilities.CLASS_TREE_KINDS.contains(parent.getKind())) {
            return false;
        }
        Element element = trees.getElement(path);
        return element != null && element.getKind() == ElementKind.RECORD;
    }

    /**
     * Converts the record to a class. The record components become
     * {@code private final} fields, the implicit canonical constructor is
     * made explicit and the remaining members are kept in the body.
     * <p>
     * When the {@link #OPTION_GENERATE_OBJECT_METHODS} option is enabled,
     * the {@code equals()}/{@code hashCode()}/{@code toString()} methods the
     * record does not declare itself are generated over the components with
     * the same generators as the Generate actions - a class would otherwise
     * fall back to {@code Object}'s identity semantics - and added to the
     * new body. All of this is done in a single tree rewrite, so the fix is
     * re-applying-safe: converting an already converted class leaves it
     * unchanged.
     */
    private static final class ConvertRecordToClassFix extends JavaFix {

        private final String text;
        private final Preferences prefs;

        ConvertRecordToClassFix(CompilationInfo info, TreePath path, String text, Preferences prefs) {
            super(info, path);
            this.text = text;
            this.prefs = prefs;
        }

        @Override
        protected String getText() {
            return text;
        }

        @Override
        protected void performRewrite(TransformationContext ctx) throws Exception {
            WorkingCopy wc = ctx.getWorkingCopy();
            TreePath path = ctx.getPath();
            ClassTree rec = (ClassTree) path.getLeaf();
            Element element = wc.getTrees().getElement(path);
            // when the fix is applied to the result of a previous
            // application, the leaf is the already converted class
            boolean record = element != null && element.getKind() == ElementKind.RECORD;
            List<Tree> generated = new ArrayList<>();
            if (record && prefs.getBoolean(OPTION_GENERATE_OBJECT_METHODS, true)) {
                List<VariableElement> components = recordComponents(wc, path, rec);
                boolean hasEquals = false;
                boolean hasHashCode = false;
                boolean hasToString = false;
                TreeUtilities tu = wc.getTreeUtilities();
                for (Tree member : rec.getMembers()) {
                    if (member.getKind() != Kind.METHOD || tu.isSynthetic(new TreePath(path, member))) {
                        continue;
                    }
                    MethodTree mth = (MethodTree) member;
                    if (mth.getName().contentEquals("equals") && mth.getParameters().size() == 1) { //NOI18N
                        hasEquals = true;
                    } else if (mth.getName().contentEquals("hashCode") && mth.getParameters().isEmpty()) { //NOI18N
                        hasHashCode = true;
                    } else if (mth.getName().contentEquals("toString") && mth.getParameters().isEmpty()) { //NOI18N
                        hasToString = true;
                    }
                }
                if (!hasEquals || !hasHashCode) {
                    generated.addAll(EqualsHashCodeGenerator.createEqualsAndHashCodeMethods(wc, path,
                            hasEquals ? null : components,
                            hasHashCode ? null : components));
                }
                if (!hasToString) {
                    generated.add(ToStringGenerator.createToStringMethod(
                            wc, components, rec.getSimpleName().toString(), false));
                }
            }
            GeneratorUtilities gu = GeneratorUtilities.get(wc);
            TreeUtilities tu = wc.getTreeUtilities();
            TreeMaker make = wc.getTreeMaker();
            List<VariableTree> components = new ArrayList<>();
            List<Tree> otherMembers = new ArrayList<>();
            for (Tree member : rec.getMembers()) {
                if (tu.isSynthetic(new TreePath(path, member))) {
                    // skip the implicit canonical constructor the compiler
                    // adds to the tree - it has no source text of its own
                    continue;
                }
                if (member.getKind() == Kind.VARIABLE && tu.isRecordComponent((VariableTree) member)) {
                    components.add((VariableTree) member);
                } else {
                    otherMembers.add(member);
                }
            }
            // a record is implicitly final: keep the finality in the class
            Set<Modifier> modifiers = EnumSet.noneOf(Modifier.class);
            for (Modifier m : rec.getModifiers().getFlags()) {
                if (m == Modifier.PUBLIC || m == Modifier.PROTECTED || m == Modifier.PRIVATE) {
                    modifiers.add(m);
                }
            }
            modifiers.add(Modifier.FINAL);
            ModifiersTree mods = make.Modifiers(modifiers, rec.getModifiers().getAnnotations());
            gu.copyComments(rec.getModifiers(), mods, true);
            gu.copyComments(rec.getModifiers(), mods, false);
            boolean hasCanonicalConstructor = false;
            for (Tree member : otherMembers) {
                if (member.getKind() == Kind.METHOD) {
                    MethodTree mth = (MethodTree) member;
                    if (mth.getReturnType() == null && isCanonicalConstructor(mth, components)) {
                        hasCanonicalConstructor = true;
                    }
                }
            }
            List<Tree> members = new ArrayList<>();
            for (VariableTree component : components) {
                VariableTree field = make.Variable(make.Modifiers(EnumSet.of(Modifier.PRIVATE, Modifier.FINAL)),
                        component.getName(),
                        component.getType(),
                        null);
                gu.copyComments(component, field, true);
                gu.copyComments(component, field, false);
                members.add(field);
            }
            if (!hasCanonicalConstructor) {
                members.add(makeCanonicalConstructor(make, rec, components));
            }
            members.addAll(otherMembers);
            members.addAll(generated);
            ClassTree nue = make.Class(mods, rec.getSimpleName(), rec.getTypeParameters(), null, rec.getImplementsClause(), List.of(), members);
            gu.copyComments(rec, nue, true);
            gu.copyComments(rec, nue, false);
            wc.rewrite(path.getLeaf(), nue);
        }

        private static List<VariableElement> recordComponents(WorkingCopy wc, TreePath path, ClassTree rec) {
            List<VariableElement> components = new ArrayList<>();
            for (Tree member : rec.getMembers()) {
                if (member.getKind() == Kind.VARIABLE && wc.getTreeUtilities().isRecordComponent((VariableTree) member)) {
                    VariableElement element = (VariableElement) wc.getTrees().getElement(new TreePath(path, member));
                    if (element != null) {
                        components.add(element);
                    }
                }
            }
            return components;
        }

        // the compiler enforces that the canonical constructor's parameters
        // are named after the record components, in order
        private static boolean isCanonicalConstructor(MethodTree mth, List<VariableTree> components) {
            List<? extends VariableTree> params = mth.getParameters();
            if (params.size() != components.size()) {
                return false;
            }
            for (int i = 0; i < params.size(); i++) {
                if (!params.get(i).getName().contentEquals(components.get(i).getName())) {
                    return false;
                }
            }
            return true;
        }

        private static MethodTree makeCanonicalConstructor(TreeMaker make, ClassTree rec, List<VariableTree> components) {
            // the implicit canonical constructor has the record's access
            Set<Modifier> flags = rec.getModifiers().getFlags().contains(Modifier.PUBLIC) ?
                    EnumSet.of(Modifier.PUBLIC) :
                    EnumSet.noneOf(Modifier.class);
            List<VariableTree> params = new ArrayList<>();
            List<StatementTree> body = new ArrayList<>();
            for (VariableTree component : components) {
                params.add(make.Variable(make.Modifiers(EnumSet.noneOf(Modifier.class)),
                        component.getName(),
                        component.getType(),
                        null));
                body.add(make.ExpressionStatement(make.Assignment(
                        make.MemberSelect(make.Identifier("this"), component.getName()), //NOI18N
                        make.Identifier(component.getName()))));
            }
            return make.Method(make.Modifiers(flags),
                    "<init>", //NOI18N
                    null,
                    List.of(),
                    params,
                    List.of(),
                    make.Block(body, false),
                    null);
        }
    }
}
