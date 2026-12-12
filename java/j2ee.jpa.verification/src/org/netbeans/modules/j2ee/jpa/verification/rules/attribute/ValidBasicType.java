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
import java.util.Collection;
import java.util.Collections;
import java.util.Set;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.Types;
import org.netbeans.api.java.source.TreeUtilities;
import org.netbeans.modules.j2ee.jpa.model.AttributeWrapper;
import org.netbeans.modules.j2ee.jpa.model.JPAAnnotations;
import org.netbeans.modules.j2ee.jpa.verification.JPAEntityAttributeCheck;
import org.netbeans.modules.j2ee.jpa.verification.JPAProblemContext;
import org.netbeans.modules.j2ee.jpa.verification.common.Utilities;
import org.netbeans.modules.j2ee.persistence.api.metadata.orm.Basic;
import org.netbeans.spi.editor.hints.ErrorDescription;
import org.netbeans.spi.java.hints.ErrorDescriptionFactory;
import org.netbeans.spi.java.hints.HintContext;
import org.openide.util.NbBundle;

/**
 * The following types are supported for Basic properties: Java primitive types,
 * wrappers of primitive types, java.lang.String, java.math.BigInteger,
 * java.math.BigDecimal, java.time.LocalDate, java.time.LocalTime,
 * java.time.LocalDateTime, java.time.OffsetTime, java.time.OffsetDateTime,
 * java.time.Instant, java.time.Year, java.util.UUID, java.util.Date,
 * java.util.Calendar, java.sql.Date, java.sql.Time, java.sql.Timestamp,
 * byte[], Byte[], char[], Character[], enums, and any other type that
 * implements Serializable.
 * <p>
 * The same check applies to both javax.persistence and jakarta.persistence.
 * Spec version differences are not checked here: java.util.UUID is listed
 * since Jakarta Persistence 3.1, java.time.Instant and java.time.Year since 3.2,
 * and 3.2 deprecates java.util.Date, java.util.Calendar and the java.sql
 * date/time types. All of them implement Serializable, so they are accepted
 * for every version anyway.
 *
 * @author Sanjeeb.Sahoo@Sun.COM
 * @author Tomasz.Slota@Sun.COM
 */
public class ValidBasicType extends JPAEntityAttributeCheck {

    private static final Collection<String> FIXED_BASIC_TYPES = Set.of(
            "java.lang.Byte", "java.lang.Character", "java.lang.Short", "java.lang.Integer", // NOI18N
            "java.lang.Long", "byte", "char", "short", "int", "long", // NOI18N
            "float", "double", "java.lang.Float", "java.lang.Double", // NOI18N
            "java.util.Date", "java.util.Calendar", // NOI18N
            "java.sql.Date", "java.sql.Time", "java.sql.Timestamp", // NOI18N
            "byte[]", "java.lang.Byte[]", "char[]", "java.lang.Character[]" // NOI18N
            );

    @Override
    public Collection<ErrorDescription> check(JPAProblemContext ctx, HintContext hc, AttributeWrapper attrib) {
        if (!(attrib.getModelElement() instanceof Basic)) {
            return null;
        }

        TreeUtilities treeUtils = ctx.getCompilationInfo().getTreeUtilities();
        Types types = ctx.getCompilationInfo().getTypes();
        TypeMirror attrType = attrib.getType();

        TypeMirror typeSerializable = treeUtils.parseType("java.io.Serializable", //NOI18N
                ctx.getJavaClass());

        TypeMirror typeEnum = treeUtils.parseType("java.lang.Enum", //NOI18N
                ctx.getJavaClass());

        TypeMirror typeCollection = treeUtils.parseType("java.util.Collection", //NOI18N
                ctx.getJavaClass());

        if (types.isAssignable(attrType, typeSerializable)
                || types.isAssignable(attrType, typeEnum)
                || types.isAssignable(attrType, typeCollection)) {
            return null;
        }

        for (String typeName : FIXED_BASIC_TYPES) {
            TypeMirror type = treeUtils.parseType(typeName,
                    ctx.getJavaClass());

            if (type != null && types.isSameType(attrType, type)) {
                return null;
            }
        }

        if (Utilities.hasAnnotation(attrib.getJavaElement(), JPAAnnotations.JAKARTA_ELEMENT_COLLECTION)
                || Utilities.hasAnnotation(attrib.getJavaElement(), JPAAnnotations.JAVAX_ELEMENT_COLLECTION)) {
            //according to annotation it's not basic  type and need to be verified in appropriate validator
            return null;
        }
        if (Utilities.hasAnnotation(attrib.getJavaElement(), JPAAnnotations.JAKARTA_EMBEDDED)
                || Utilities.hasAnnotation(attrib.getJavaElement(), JPAAnnotations.JAVAX_EMBEDDED)) {
            //@Embedded, see also #167419
            return null;
        }
        Tree elementTree = ctx.getCompilationInfo().getTrees().getTree(attrib.getJavaElement());

        Utilities.TextSpan underlineSpan = Utilities.getUnderlineSpan(
                ctx.getCompilationInfo(), elementTree);

        ErrorDescription error = ErrorDescriptionFactory.forSpan(
                hc,
                underlineSpan.getStartOffset(),
                underlineSpan.getEndOffset(),
                NbBundle.getMessage(ValidBasicType.class, "MSG_ValidBasicType"));//TODO: may need to have "error" as default
        return Collections.singleton(error);
    }
}
