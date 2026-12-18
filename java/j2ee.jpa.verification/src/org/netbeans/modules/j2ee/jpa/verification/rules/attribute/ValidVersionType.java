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
package org.netbeans.modules.j2ee.jpa.verification.rules.attribute;

import com.sun.source.tree.Tree;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Set;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.Types;
import org.netbeans.api.java.source.TreeUtilities;
import org.netbeans.modules.j2ee.jpa.model.AttributeWrapper;
import org.netbeans.modules.j2ee.jpa.model.JPAHelper;
import org.netbeans.modules.j2ee.jpa.verification.JPAEntityAttributeCheck;
import org.netbeans.modules.j2ee.jpa.verification.JPAProblemContext;
import org.netbeans.modules.j2ee.jpa.verification.common.Utilities;
import org.netbeans.modules.j2ee.persistence.api.metadata.orm.Version;
import org.netbeans.modules.j2ee.persistence.dd.common.Persistence;
import org.netbeans.spi.editor.hints.ErrorDescription;
import org.netbeans.spi.java.hints.ErrorDescriptionFactory;
import org.netbeans.spi.java.hints.HintContext;
import org.openide.util.NbBundle;

/**
 * @author Tomasz.Slota@Sun.COM
 */
public class ValidVersionType extends JPAEntityAttributeCheck {

    private static final Collection<String> VALID_VERSION_TYPES = Set.of(
            "java.lang.Short", "java.lang.Integer", // NOI18N
            "java.lang.Long", "short", "int", "long", // NOI18N
            "java.sql.Timestamp" // NOI18N
            );

    // added in Jakarta Persistence 3.2
    private static final Collection<String> VALID_VERSION_TYPES_3_2 = Set.of(
            "java.time.Instant", "java.time.LocalDateTime" // NOI18N
            );

    @Override
    public Collection<ErrorDescription> check(JPAProblemContext ctx, HintContext hc, AttributeWrapper attrib) {
        if (attrib.getModelElement() instanceof Version) {
            TreeUtilities treeUtils = ctx.getCompilationInfo().getTreeUtilities();
            Types types = ctx.getCompilationInfo().getTypes();
            TypeMirror attrType = attrib.getType();
            boolean is32 = JPAHelper.isAtLeast(ctx.getJpaVersion(), Persistence.VERSION_3_2);

            Collection<String> validTypes = VALID_VERSION_TYPES;
            if (is32) {
                validTypes = new ArrayList<>(VALID_VERSION_TYPES);
                validTypes.addAll(VALID_VERSION_TYPES_3_2);
            }
            for (String typeName : validTypes) {
                TypeMirror type = treeUtils.parseType(typeName,
                        ctx.getJavaClass());

                if (type != null && types.isSameType(attrType, type)) {
                    return null;
                }
            }
            Tree elementTree = ctx.getCompilationInfo().getTrees().getTree(attrib.getJavaElement());

            Utilities.TextSpan underlineSpan = Utilities.getUnderlineSpan(
                    ctx.getCompilationInfo(), elementTree);

            ErrorDescription error = ErrorDescriptionFactory.forSpan(
                    hc,
                    underlineSpan.getStartOffset(),
                    underlineSpan.getEndOffset(),
                    NbBundle.getMessage(ValidVersionType.class,
                            is32 ? "MSG_InvalidVersionType_3_2" : "MSG_InvalidVersionType"));//TODO: may need to have "error" fo some/ warning for another
            return Collections.singleton(error);

        }

        return null;
    }
}
