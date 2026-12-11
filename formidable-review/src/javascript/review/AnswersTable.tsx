import React from 'react';
import {
    Button,
    Paper,
    Table,
    TableBody,
    TableBodyCell,
    TableHead,
    TableHeadCell,
    TablePagination,
    TableRow,
    Typography,
    Visibility
} from '@jahia/moonstone';
import {useTranslation} from 'react-i18next';
import type {Answer, FormFields} from './review.types';
import {columnFields, formatDate, labelOf, PAGE_SIZE_OPTIONS, valueOf} from './review.utils';
import {StatusChip} from './StatusChip';

interface AnswersTableProps {
    answers: Answer[];
    fields: FormFields;
    selectedId: string | null;
    totalCount: number;
    currentPage: number;
    pageSize: number;
    onSelect: (answer: Answer) => void;
    onPageChange: (page: number) => void;
    onPageSizeChange: (size: number) => void;
}

const DATE_WIDTH = 170;
const STATUS_WIDTH = 130;
const ASSIGNEE_WIDTH = 130;
const VIEW_WIDTH = 100;
const FIXED = DATE_WIDTH + STATUS_WIDTH + ASSIGNEE_WIDTH + VIEW_WIDTH;

/** The answers of the page as a table: date, the first fields of the form, status, assignee. A click opens the answer. */
export const AnswersTable = ({
    answers,
    fields,
    selectedId,
    totalCount,
    currentPage,
    pageSize,
    onSelect,
    onPageChange,
    onPageSizeChange
}: AnswersTableProps) => {
    const {t} = useTranslation('formidable-review');
    const columns = columnFields(fields, answers);
    const share = columns.length > 0 ? `calc((100% - ${FIXED}px) / ${columns.length})` : undefined;

    return (
        <Paper hasPadding={false} style={{display: 'flex', flexDirection: 'column', height: '100%', borderRadius: 0, minWidth: 0}}>
            <div data-sel-role="review-table" style={{flex: 1, overflow: 'auto', minHeight: 0}}>
                <Table style={{minWidth: `${FIXED + Math.max(columns.length, 1) * 140}px`}}>
                    <TableHead>
                        <TableRow>
                            <TableHeadCell width={`${DATE_WIDTH}px`}>{t('review.table.date')}</TableHeadCell>
                            {columns.map(name => (
                                <TableHeadCell key={name} width={share}>{labelOf(name, fields)}</TableHeadCell>
                            ))}
                            <TableHeadCell width={`${STATUS_WIDTH}px`}>{t('review.table.status')}</TableHeadCell>
                            <TableHeadCell width={`${ASSIGNEE_WIDTH}px`}>{t('review.table.assignee')}</TableHeadCell>
                            <TableHeadCell width={`${VIEW_WIDTH}px`} textAlign="right"/>
                        </TableRow>
                    </TableHead>
                    <TableBody>
                        {answers.map(answer => (
                            <TableRow
                                key={answer.id}
                                isHighlighted={selectedId === answer.id}
                                tabIndex={0}
                                data-answer-id={answer.id}
                                style={{cursor: 'pointer', outline: 'none'}}
                                onClick={() => onSelect(answer)}
                                onKeyDown={event => {
                                    if (event.key === 'Enter' || event.key === ' ') {
                                        event.preventDefault();
                                        onSelect(answer);
                                    }
                                }}
                            >
                                <TableBodyCell width={`${DATE_WIDTH}px`} isScrollable>{formatDate(answer.submittedAt)}</TableBodyCell>
                                {columns.map(name => (
                                    <TableBodyCell key={name} width={share} isScrollable>{valueOf(answer, name)}</TableBodyCell>
                                ))}
                                <TableBodyCell width={`${STATUS_WIDTH}px`}><StatusChip status={answer.status}/></TableBodyCell>
                                <TableBodyCell width={`${ASSIGNEE_WIDTH}px`} isScrollable>{answer.assignee ?? ''}</TableBodyCell>
                                <TableBodyCell width={`${VIEW_WIDTH}px`} textAlign="right">
                                    <Button
                                        variant="ghost"
                                        size="small"
                                        icon={<Visibility/>}
                                        label={t('review.table.open')}
                                        onClick={event => {
                                            event.stopPropagation();
                                            onSelect(answer);
                                        }}
                                    />
                                </TableBodyCell>
                            </TableRow>
                        ))}
                    </TableBody>
                </Table>
            </div>
            <div style={{padding: '0 16px 16px'}}>
                <TablePagination
                    rowsPerPage={pageSize}
                    rowsPerPageOptions={PAGE_SIZE_OPTIONS}
                    totalNumberOfRows={totalCount}
                    currentPage={currentPage}
                    label={{rowsPerPage: t('review.table.rowsPerPage'), of: t('review.table.of')}}
                    onRowsPerPageChange={onPageSizeChange}
                    onPageChange={onPageChange}
                />
                <Typography variant="caption">{t('review.table.total', {count: totalCount})}</Typography>
            </div>
        </Paper>
    );
};
