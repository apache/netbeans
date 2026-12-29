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
package org.netbeans.modules.j2ee.persistence.spi.jpql;

import org.eclipse.persistence.jpa.jpql.parser.InputParameter;
import org.eclipse.persistence.jpa.jpql.parser.JPQLGrammar;
import org.eclipse.persistence.jpa.jpql.tools.DefaultGrammarValidator;
import org.eclipse.persistence.jpa.jpql.tools.DefaultJPQLQueryHelper;

/**
 * Query helper which also accepts input parameters in the SET clause of an
 * update statement. The specification allows this since JPA 2.1, but
 * EclipseLink's {@link DefaultGrammarValidator} only accepts input parameters
 * in the WHERE and HAVING clauses and reports a false error.
 *
 */
public final class JPQLQueryHelper extends DefaultJPQLQueryHelper {

    public JPQLQueryHelper(JPQLGrammar grammar) {
        super(grammar);
    }

    @Override
    protected DefaultGrammarValidator buildGrammarValidator(JPQLGrammar grammar) {
        return new GrammarValidator(grammar);
    }

    private static final class GrammarValidator extends DefaultGrammarValidator {

        GrammarValidator(JPQLGrammar grammar) {
            super(grammar);
        }

        @Override
        protected boolean isInputParameterInValidLocation(InputParameter expression) {
            return super.isInputParameterInValidLocation(expression) || isInUpdateClause(expression);
        }

        private boolean isInUpdateClause(InputParameter expression) {
            OwningClauseVisitor visitor = getOwningClauseVisitor();
            try {
                expression.accept(visitor);
                return visitor.updateClause != null;
            } finally {
                visitor.dispose();
            }
        }
    }
}
