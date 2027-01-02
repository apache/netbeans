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
package org.netbeans.modules.j2ee.jpa.verification.rules.entity;

import com.sun.source.tree.Tree;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import javax.lang.model.element.Element;
import javax.lang.model.element.TypeElement;
import org.netbeans.modules.j2ee.jpa.model.JPAAnnotations;
import org.netbeans.modules.j2ee.jpa.model.JPAHelper;
import org.netbeans.modules.j2ee.jpa.model.ModelUtils;
import org.netbeans.modules.j2ee.jpa.verification.common.ProblemContext;
import org.netbeans.spi.editor.hints.ErrorDescription;
import org.openide.util.NbBundle;
import org.netbeans.modules.j2ee.jpa.verification.JPAProblemContext;
import org.netbeans.modules.j2ee.jpa.verification.common.Utilities;
import org.netbeans.spi.editor.hints.Severity;
import org.netbeans.spi.java.hints.ErrorDescriptionFactory;
import org.netbeans.spi.java.hints.Hint;
import org.netbeans.spi.java.hints.HintContext;
import org.netbeans.spi.java.hints.TriggerPattern;
import org.netbeans.spi.java.hints.TriggerPatterns;

/**
 *
 * @author Tomasz.Slota@Sun.COM
 */
@Hint(id = "o.n.m.j2ee.jpa.verification.LegalCombinationOfAnnotations",
        displayName = "#LegalCombinationOfAnnotations.display.name",
        description = "#LegalCombinationOfAnnotations.desc",
        category = "javaee/jpa",
        enabled = true,
        severity = Severity.ERROR,
        suppressWarnings = "LegalCombinationOfAnnotations")
@NbBundle.Messages({
    "LegalCombinationOfAnnotations.display.name=Verify combinations of jpa annitations",
    "LegalCombinationOfAnnotations.desc=Some JPA annotations may not be applied to the same element at the same time"})
public class LegalCombinationOfAnnotations {
    //TODO: Add more rules

    private static final Collection<IllegalCombination> ILLEGAL_CLASS_COMBINATIONS = List.of(
            new IllegalCombination(Collections.singleton(JPAAnnotations.JAKARTA_ENTITY), 
                    List.of(JPAAnnotations.JAKARTA_EMBEDDABLE, JPAAnnotations.JAKARTA_MAPPED_SUPERCLASS),
            Collections.singleton(JPAAnnotations.JAVAX_ENTITY),
                    List.of(JPAAnnotations.JAVAX_EMBEDDABLE, JPAAnnotations.JAVAX_MAPPED_SUPERCLASS)),
            new IllegalCombination(Collections.singleton(JPAAnnotations.JAKARTA_TABLE), 
                    Collections.singleton(JPAAnnotations.JAKARTA_MAPPED_SUPERCLASS),
            Collections.singleton(JPAAnnotations.JAVAX_TABLE),
                    Collections.singleton(JPAAnnotations.JAVAX_MAPPED_SUPERCLASS)));
    private static final Collection<IllegalCombination> ILLEGAL_ATTR_COMBINATIONS = List.of();

    @TriggerPatterns(value = {
        @TriggerPattern(value = JPAAnnotations.JAKARTA_ENTITY), //@TriggerPattern(value = JPAAnnotations.EMBEDDABLE),
        //@TriggerPattern(value = JPAAnnotations.MAPPED_SUPERCLASS)
        @TriggerPattern(value = JPAAnnotations.JAVAX_ENTITY)
    })
    public static Collection<ErrorDescription> apply(HintContext hc) {
        if (hc.isCanceled() || !JPAHelper.isAnnotationTrigger(hc.getPath())) {//NOI18N
            return null;//we pass only if it is an annotation
        }

        final JPAProblemContext ctx = ModelUtils.getOrCreateCachedContext(hc);
        if (ctx == null || hc.isCanceled()) {
            return null;
        }

        TypeElement subject = ctx.getJavaClass();

        List<ErrorDescription> problemsFound = new ArrayList<>();

        Collection<String> annotationsOnClass = ModelUtils.extractAnnotationNames(subject);

        for (IllegalCombination ic : ILLEGAL_CLASS_COMBINATIONS) {
            ic.check(ctx, hc, subject, problemsFound, annotationsOnClass);
        }

        for (Element elem : subject.getEnclosedElements()) {
            Collection<String> annotationsOnElement = ModelUtils.extractAnnotationNames(elem);

            for (IllegalCombination ic : ILLEGAL_ATTR_COMBINATIONS) {
                ic.check(ctx, hc, elem, problemsFound, annotationsOnElement);
            }
        }

        return problemsFound;
    }

    private static class IllegalCombination {

        private final Collection<String> jakarta_set1;
        private final Collection<String> jakarta_set2;
        private final Collection<String> javax_set1;
        private final Collection<String> javax_set2;

        IllegalCombination(Collection<String> jakarta_set1, Collection<String> jakarta_set2,
                Collection<String> javax_set1, Collection<String> javax_set2) {
            this.jakarta_set1 = jakarta_set1;
            this.jakarta_set2 = jakarta_set2;
            this.javax_set1 = javax_set1;
            this.javax_set2 = javax_set2;
        }

        void check(ProblemContext ctx,
                HintContext hc,
                Element elem,
                Collection<ErrorDescription> errorList,
                Collection<String> annotations) {

            for (String ann : annotations) {
                Collection<String> set1 = ann.startsWith(JPAAnnotations.JAKARTA_PERSISTENCE_PACKAGE_PREFIX)
                        ? jakarta_set1
                        : javax_set1;
                Collection<String> set2 = ann.startsWith(JPAAnnotations.JAKARTA_PERSISTENCE_PACKAGE_PREFIX)
                        ? jakarta_set2
                        : javax_set2;
                if (set1.contains(ann)) {
                    for (String forbiddenAnn : set2) {
                        if (annotations.contains(forbiddenAnn)) {
                            Tree elementTree = ctx.getCompilationInfo().getTrees().getTree(elem);

                            Utilities.TextSpan underlineSpan = Utilities.getUnderlineSpan(
                                    ctx.getCompilationInfo(), elementTree);

                            ErrorDescription error = ErrorDescriptionFactory.forSpan(
                                    hc,
                                    underlineSpan.getStartOffset(),
                                    underlineSpan.getEndOffset(),
                                    NbBundle.getMessage(LegalCombinationOfAnnotations.class, "MSG_IllegalAnnotationCombination", ModelUtils.shortAnnotationName(ann), ModelUtils.shortAnnotationName(forbiddenAnn)));

                            errorList.add(error);
                        }
                    }
                }
            }
        }
    }
}
